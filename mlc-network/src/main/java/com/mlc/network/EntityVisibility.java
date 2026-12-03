package com.mlc.network;

import net.minecraft.server.level.ServerLevel;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class EntityVisibility {
    private final Plugin plugin;

    private static final class Viewer {
        final Set<Entity> hidden = new HashSet<>();
        final Map<Entity, Occlusion> observations = new HashMap<>();
        Future<List<Occlusion>> pending;
        int cursor;
    }

    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private ExecutorService workers;
    private int workerCount;

    private record Target(Entity entity, BoundingBox box) {}
    private record Occlusion(Target target, Vector eye, boolean hidden) {}

    EntityVisibility(Plugin plugin) {
        this.plugin = plugin;
    }

    void configure(NetworkSettings.Culling config) {
        int threads = config.enabled() ? config.raytraceThreads() : 0;
        if (threads == workerCount) return;
        close();
        workerCount = threads;
        if (threads > 0) {
            workers = Executors.newFixedThreadPool(threads,
                Thread.ofPlatform().daemon().name("mlc-raytrace-", 0).factory());
        }
    }

    void update(Player player, NetworkSettings.Culling culling, NetworkSettings.Afk afk, boolean idle, boolean cullDue) {
        boolean spectator = player.getGameMode() == GameMode.SPECTATOR;
        if ((!culling.enabled() || spectator) && !idle) {
            restore(player);
            return;
        }

        Viewer viewer = viewers.computeIfAbsent(player.getUniqueId(), ignored -> new Viewer());
        Location eye = player.getEyeLocation();
        Vector startEye = eye.toVector();
        collectResults(viewer);
        int search = culling.enabled() ? culling.distance() : 0;
        if (idle) search = Math.max(search, player.getSendViewDistance() * 16 + 16);
        var candidates = new ArrayList<Entity>();
        if (search > 0) candidates.addAll(player.getNearbyEntities(search, search, search));
        var nearby = new HashSet<>(candidates);
        viewer.observations.keySet().retainAll(nearby);
        viewer.hidden.removeIf(entity -> {
            if (entity.isValid() && nearby.contains(entity)) return false;
            player.showEntity(plugin, entity);
            return true;
        });
        if (candidates.isEmpty()) return;
        boolean enoughTracked = culling.threshold() <= 0
            || candidates.stream().filter(entity -> entity.isTrackedBy(player) || viewer.hidden.contains(entity))
                .limit(culling.threshold()).count() >= culling.threshold();
        candidates.sort(java.util.Comparator.comparingInt(Entity::getEntityId));
        int checks = 0;
        int inspected = 0;
        int start = Math.floorMod(viewer.cursor, candidates.size());
        var targets = new ArrayList<Target>();
        boolean canSchedule = cullDue && workers != null && viewer.pending == null;
        for (int step = 0; step < candidates.size(); step++) {
            Entity entity = candidates.get((start + step) % candidates.size());
            if (!entity.isValid() || entity.getWorld() != player.getWorld()) continue;
            boolean ownerHook = entity instanceof FishHook hook && player.equals(hook.getShooter());
            boolean excluded = culling.excluded().contains(entity.getType()) || ownerHook;
            double distance = eye.distanceSquared(entity.getLocation());
            boolean hidden = !ownerHook && idle && distance >= square(afk.entities());
            boolean test = !hidden && !excluded && culling.enabled() && !spectator && enoughTracked
                && !entity.isGlowing() && !(entity instanceof Firework)
                && distance > square(culling.visible()) && distance <= square(culling.distance())
                && (viewer.hidden.contains(entity) || entity.isTrackedBy(player));
            if (test) {
                var box = entity.getBoundingBox();
                var observation = viewer.observations.get(entity);
                hidden = observation != null && observation.hidden()
                    && observation.eye().distanceSquared(startEye) <= 1
                    && observation.target().box().getCenter().distanceSquared(box.getCenter()) <= 1;
                if (canSchedule && checks < culling.checks()) {
                    targets.add(new Target(entity, box));
                    checks++;
                    inspected = step + 1;
                }
            } else {
                viewer.observations.remove(entity);
            }
            if (hidden) {
                if (viewer.hidden.add(entity)) player.hideEntity(plugin, entity);
            } else if (viewer.hidden.remove(entity)) {
                player.showEntity(plugin, entity);
            }
        }
        if (!targets.isEmpty()) {
            var level = ((CraftWorld) eye.getWorld()).getHandle();
            int minY = eye.getWorld().getMinHeight();
            int maxY = eye.getWorld().getMaxHeight();
            Vector predicted = culling.predictMovement() ? predictedEye(player, startEye) : null;
            viewer.pending = workers.submit(() -> traceBatch(level, minY, maxY, startEye, predicted,
                targets, culling.fastRaytrace()));
            viewer.cursor = (start + inspected) % candidates.size();
        }
    }

    private void collectResults(Viewer viewer) {
        if (viewer.pending == null || !viewer.pending.isDone()) return;
        try {
            for (Occlusion result : viewer.pending.get()) {
                viewer.observations.put(result.target().entity(), result);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException error) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "MLC 实体遮挡计算失败", error.getCause());
        } finally {
            viewer.pending = null;
        }
    }

    private static Vector predictedEye(Player player, Vector eye) {
        var handle = ((CraftPlayer) player).getHandle();
        var velocity = handle.getDeltaMovement().add(handle.getKnownMovement());
        if (velocity.lengthSqr() < 0.06) return null;
        return eye.clone().add(new Vector(velocity.x() * 1.91, velocity.y() * 1.98, velocity.z() * 1.91));
    }

    private static List<Occlusion> traceBatch(ServerLevel level, int minY, int maxY, Vector eye, Vector predicted,
                                               List<Target> targets, boolean fast) {
        var results = new ArrayList<Occlusion>(targets.size());
        for (Target target : targets) {
            if (Thread.currentThread().isInterrupted()) break;
            boolean hidden = true;
            for (Vector point : visibleCorners(eye, target.box())) {
                if (clear(level, minY, maxY, eye, point, fast)
                        || (predicted != null && clear(level, minY, maxY, predicted, point, fast))) {
                    hidden = false;
                    break;
                }
            }
            results.add(new Occlusion(target, eye, hidden));
        }
        return results;
    }

    private static List<Vector> visibleCorners(Vector eye, BoundingBox box) {
        if (box.getWidthX() <= 0.25 && box.getHeight() <= 0.25 && box.getWidthZ() <= 0.25) {
            return List.of(box.getCenter());
        }
        boolean nearMinX = eye.getX() < (box.getMinX() + box.getMaxX()) / 2;
        boolean nearMinY = eye.getY() < (box.getMinY() + box.getMaxY()) / 2;
        boolean nearMinZ = eye.getZ() < (box.getMinZ() + box.getMaxZ()) / 2;
        double nx = nearMinX ? box.getMinX() : box.getMaxX();
        double ny = nearMinY ? box.getMinY() : box.getMaxY();
        double nz = nearMinZ ? box.getMinZ() : box.getMaxZ();
        double fx = nearMinX ? box.getMaxX() : box.getMinX();
        double fy = nearMinY ? box.getMaxY() : box.getMinY();
        double fz = nearMinZ ? box.getMaxZ() : box.getMinZ();
        return List.of(new Vector(nx, ny, nz), new Vector(fx, ny, nz), new Vector(nx, fy, nz), new Vector(nx, ny, fz),
            new Vector(fx, fy, nz), new Vector(fx, ny, fz), new Vector(nx, fy, fz));
    }

    private static boolean clear(ServerLevel level, int minY, int maxY, Vector eye, Vector target, boolean fast) {
        Vector delta = target.clone().subtract(eye);
        double distance = delta.length();
        if (distance < 0.1) return true;
        if (!fast) return clearDda(level, minY, maxY, eye, delta);
        Vector direction = delta.multiply(1 / distance);
        for (int step = 1; step <= distance; step++) {
            int x = (int) Math.floor(eye.getX() + direction.getX() * step);
            int y = (int) Math.floor(eye.getY() + direction.getY() * step);
            int z = (int) Math.floor(eye.getZ() + direction.getZ() * step);
            if (blocked(level, minY, maxY, x, y, z)) return false;
        }
        return true;
    }

    private static boolean clearDda(ServerLevel level, int minY, int maxY, Vector start, Vector delta) {
        int x = start.getBlockX(), y = start.getBlockY(), z = start.getBlockZ();
        double dx = delta.getX(), dy = delta.getY(), dz = delta.getZ();
        double tx = firstBoundary(start.getX(), x, dx);
        double ty = firstBoundary(start.getY(), y, dy);
        double tz = firstBoundary(start.getZ(), z, dz);
        while (Math.min(tx, Math.min(ty, tz)) < 1) {
            if (tx <= ty && tx <= tz) {
                x += dx > 0 ? 1 : -1;
                tx += 1 / Math.abs(dx);
            } else if (ty <= tz) {
                y += dy > 0 ? 1 : -1;
                ty += 1 / Math.abs(dy);
            } else {
                z += dz > 0 ? 1 : -1;
                tz += 1 / Math.abs(dz);
            }
            if (blocked(level, minY, maxY, x, y, z)) return false;
        }
        return true;
    }

    private static double firstBoundary(double start, int block, double delta) {
        if (delta == 0) return Double.POSITIVE_INFINITY;
        return ((delta > 0 ? block + 1 : block) - start) / delta;
    }

    private static boolean blocked(ServerLevel level, int minY, int maxY, int x, int y, int z) {
        if (y < minY || y >= maxY) return false;
        var chunk = level.getChunkIfLoaded(x >> 4, z >> 4);
        if (chunk == null) return true;
        var section = chunk.getSections()[(y - minY) >> 4];
        return ChunkEdges.blocksView(section.getBlockState(x & 15, y & 15, z & 15));
    }

    void restore(Player player) {
        Viewer viewer = viewers.remove(player.getUniqueId());
        if (viewer == null) return;
        if (viewer.pending != null) viewer.pending.cancel(true);
        for (Entity entity : viewer.hidden) player.showEntity(plugin, entity);
    }

    void close() {
        for (Viewer viewer : viewers.values()) {
            if (viewer.pending != null) viewer.pending.cancel(true);
            viewer.pending = null;
            viewer.observations.clear();
        }
        if (workers != null) workers.shutdownNow();
        workers = null;
        workerCount = 0;
    }

    private static int square(int value) {
        return value * value;
    }
}
