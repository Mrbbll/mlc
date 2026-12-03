package com.mlc.network;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

final class EntityVisibility implements Listener {
    private static final double COLLISION_EPSILON = 1E-7;
    private static final LevelChunkSection[] EMPTY_SECTIONS = new LevelChunkSection[0];

    private final Plugin plugin;
    private final Map<UUID, Viewer> viewers = new ConcurrentHashMap<>();

    private volatile NetworkSettings.Culling cullingConfig;
    private volatile NetworkSettings.Afk afkConfig;

    private ExecutorService workers;
    private Thread coordinator;
    private final AtomicBoolean running = new AtomicBoolean();
    private int workerCount;

    private volatile long lastElapsedMs;
    private volatile long lastDelayMs;

    @FunctionalInterface
    interface BlockOccludeLookup {
        boolean isOccluding(int x, int y, int z);
    }

    record CullingStats(long elapsedMs, long delayMs, int hiddenEntities, int threads, boolean fastRaytrace) {}

    private static final class TrackedEntity {
        final int entityId;
        final Entity bukkitEntity;
        final net.minecraft.world.entity.Entity nmsEntity;
        final boolean ownerHook;
        volatile boolean hiddenByCulling;
        volatile boolean hiddenByAfk;
        boolean appliedHidden;

        TrackedEntity(Entity bukkitEntity, net.minecraft.world.entity.Entity nmsEntity, boolean ownerHook) {
            this.entityId = bukkitEntity.getEntityId();
            this.bukkitEntity = bukkitEntity;
            this.nmsEntity = nmsEntity;
            this.ownerHook = ownerHook;
        }
    }

    private static final class Viewer {
        final UUID playerId;
        final Player player;
        final ServerPlayer nmsPlayer;
        final ConcurrentHashMap<Integer, TrackedEntity> tracked = new ConcurrentHashMap<>(32);
        final AtomicInteger hiddenCount = new AtomicInteger();
        volatile boolean shouldCull = true;
        volatile boolean afk;

        Viewer(Player player) {
            this.playerId = player.getUniqueId();
            this.player = player;
            this.nmsPlayer = ((CraftPlayer) player).getHandle();
        }
    }

    EntityVisibility(Plugin plugin) {
        this.plugin = plugin;
    }

    void configure(NetworkSettings.Culling culling, NetworkSettings.Afk afk) {
        this.cullingConfig = culling;
        this.afkConfig = afk;

        int desiredThreads = culling != null && culling.enabled() ? culling.raytraceThreads() : 0;
        if (desiredThreads == workerCount) return;

        stopRaytracer();
        workerCount = desiredThreads;
        if (desiredThreads > 0) {
            workers = Executors.newFixedThreadPool(desiredThreads, r -> {
                Thread thread = new Thread(r, "mlc-raytrace");
                thread.setDaemon(true);
                thread.setPriority(Thread.NORM_PRIORITY - 1);
                return thread;
            });
            running.set(true);
            coordinator = Thread.ofPlatform().daemon().name("mlc-culling-loop").start(this::raytraceLoop);
        }
    }

    void add(Player player, boolean scanImmediately) {
        Viewer viewer = new Viewer(player);
        Viewer previous = viewers.put(player.getUniqueId(), viewer);
        if (previous != null) {
            previous.tracked.clear();
        }
        if (scanImmediately) {
            scanTrackedEntities(player, viewer);
        } else {
            // Delay 1 tick so Moonrise chunk loader is initialized after PlayerJoinEvent.
            Bukkit.getScheduler().runTask(plugin, () -> scanTrackedEntities(player, viewer));
        }
    }

    private void scanTrackedEntities(Player player, Viewer viewer) {
        if (!player.isOnline() || viewers.get(player.getUniqueId()) != viewer) return;
        for (Chunk chunk : player.getSentChunks()) {
            for (Entity entity : chunk.getEntities()) {
                if (entity instanceof Player) continue;
                if (!entity.isTrackedBy(player)) continue;
                viewer.tracked.computeIfAbsent(entity.getEntityId(),
                    ignored -> new TrackedEntity(entity, ((CraftEntity) entity).getHandle(), isOwnerHook(player, entity)));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTrackEntity(PlayerTrackEntityEvent event) {
        Player player = event.getPlayer();
        Entity entity = event.getEntity();
        if (entity instanceof Player) return; // Never hide players; doing so removes them from the tab list.
        Viewer viewer = viewers.get(player.getUniqueId());
        if (viewer == null) return;
        int entityId = entity.getEntityId();
        if (viewer.tracked.containsKey(entityId)) return;

        NetworkSettings.Culling culling = this.cullingConfig;
        NetworkSettings.Afk afk = this.afkConfig;
        boolean ownerHook = isOwnerHook(player, entity);
        double distSq = player.getEyeLocation().distanceSquared(entity.getLocation());

        boolean hideByCulling = false;
        if (culling != null && culling.enabled() && viewer.shouldCull
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.hasPermission("mlc.network.culling.disable")
                && !ownerHook
                && !(entity instanceof Firework)
                && !entity.isGlowing()
                && !culling.excluded().contains(entity.getType())
                && distSq > square(culling.visible())
                && distSq <= square(culling.distance())) {
            hideByCulling = true;
        }

        boolean hideByAfk = viewer.afk && afk != null && afk.enabled() && afk.entityTrackingEnabled()
            && !ownerHook && distSq >= square(afk.entities());

        TrackedEntity te = new TrackedEntity(entity, ((CraftEntity) entity).getHandle(), ownerHook);
        te.hiddenByCulling = hideByCulling;
        te.hiddenByAfk = hideByAfk;
        if (hideByCulling || hideByAfk) {
            te.appliedHidden = true;
            viewer.hiddenCount.incrementAndGet();
            player.hideEntity(plugin, entity);
            event.setCancelled(true);
        }
        viewer.tracked.put(entityId, te);
    }

    void updateAfk(Player player, NetworkSettings.Afk afk, boolean idle) {
        Viewer viewer = viewers.get(player.getUniqueId());
        if (viewer == null) return;
        boolean enableAfk = idle && afk.enabled() && afk.entityTrackingEnabled();
        viewer.afk = enableAfk;

        Location eye = enableAfk ? player.getEyeLocation() : null;
        double thresholdSq = enableAfk ? square(afk.entities()) : 0.0;
        boolean serverRunning = MinecraftServer.getServer().isRunning();

        Iterator<TrackedEntity> iterator = viewer.tracked.values().iterator();
        while (iterator.hasNext()) {
            TrackedEntity te = iterator.next();
            if (!te.bukkitEntity.isValid() || te.bukkitEntity.getWorld() != player.getWorld()) {
                if (te.appliedHidden) {
                    te.appliedHidden = false;
                    viewer.hiddenCount.decrementAndGet();
                    if (serverRunning && te.bukkitEntity.isValid()) {
                        player.showEntity(plugin, te.bukkitEntity);
                    }
                }
                iterator.remove();
                continue;
            }
            if (!enableAfk) {
                te.hiddenByAfk = false;
            } else {
                te.hiddenByAfk = !te.ownerHook && eye.distanceSquared(te.bukkitEntity.getLocation()) >= thresholdSq;
            }
            applyVisibility(viewer, te, serverRunning);
        }
    }

    void clearCulling(Player player) {
        Viewer viewer = viewers.get(player.getUniqueId());
        if (viewer == null) return;
        viewer.shouldCull = true;
        boolean serverRunning = MinecraftServer.getServer().isRunning();
        for (TrackedEntity te : viewer.tracked.values()) {
            te.hiddenByCulling = false;
            applyVisibility(viewer, te, serverRunning);
        }
    }

    void restore(Player player) {
        Viewer viewer = viewers.remove(player.getUniqueId());
        if (viewer == null) return;
        boolean serverRunning = MinecraftServer.getServer().isRunning();
        if (serverRunning && player.isOnline()) {
            for (TrackedEntity te : viewer.tracked.values()) {
                if (te.appliedHidden && te.bukkitEntity.isValid()) {
                    player.showEntity(plugin, te.bukkitEntity);
                }
            }
        }
        viewer.tracked.clear();
        viewer.hiddenCount.set(0);
    }

    void stopRaytracer() {
        running.set(false);
        if (coordinator != null) {
            coordinator.interrupt();
            coordinator = null;
        }
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
        workerCount = 0;
        lastElapsedMs = 0;
        lastDelayMs = 0;
    }

    void close() {
        stopRaytracer();
        for (Viewer viewer : viewers.values()) {
            restore(viewer.player);
        }
        viewers.clear();
    }

    CullingStats stats() {
        int hidden = 0;
        for (Viewer viewer : viewers.values()) {
            hidden += Math.max(0, viewer.hiddenCount.get());
        }
        NetworkSettings.Culling cfg = this.cullingConfig;
        return new CullingStats(lastElapsedMs, lastDelayMs, hidden, workerCount, cfg != null && cfg.fastRaytrace());
    }

    void runBenchmark(Player sender, boolean singleThread) {
        ExecutorService pool = workers;
        NetworkSettings.Culling cfg = this.cullingConfig;
        if (pool == null || cfg == null || !cfg.enabled()) {
            sender.sendMessage("请先启用 entity-culling 再运行基准测试。");
            return;
        }
        final int dataSize = 100_000;
        Location eye = sender.getEyeLocation();
        Vec3 from = new Vec3(eye.getX(), eye.getY(), eye.getZ());
        int viewDist = Math.max(2, sender.getWorld().getViewDistance() - 2);
        int range = 16 * viewDist;
        int minY = sender.getWorld().getMinHeight();
        int maxY = (int) Math.floor(from.y) + 48;
        ServerLevel level = ((CraftWorld) sender.getWorld()).getHandle();
        boolean fast = cfg.fastRaytrace();
        int threads = singleThread ? 1 : Math.max(1, workerCount);
        sender.sendMessage("正在准备基准测试数据（" + (singleThread ? "单线程" : threads + " 线程") + "）...");

        CompletableFuture.runAsync(() -> {
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            Vec3[] dataset = new Vec3[dataSize];
            for (int i = 0; i < dataSize; i++) {
                dataset[i] = new Vec3(
                    from.x + rng.nextInt(-range, range + 1),
                    rng.nextInt(minY, Math.max(minY + 1, maxY + 1)),
                    from.z + rng.nextInt(-range, range + 1)
                );
            }
            AtomicInteger count = new AtomicInteger();
            AtomicBoolean active = new AtomicBoolean(true);
            List<Future<?>> jobs = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                jobs.add(pool.submit(() -> {
                    int idx = 0;
                    while (active.get() && !Thread.currentThread().isInterrupted()) {
                        raytraceWorld(from, dataset[idx++], level, fast);
                        if (idx == dataSize) idx = 0;
                        count.incrementAndGet();
                    }
                }));
            }
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                active.set(false);
                for (Future<?> job : jobs) job.cancel(true);
            }
            int total = count.get();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (sender.isOnline()) {
                    sender.sendMessage("射线检测 1 秒内完成 " + total + " 次（约每游戏刻最多 " + (total / 7 / 20) + " 个实体，仅供参考）。");
                }
            });
        });
    }

    private void raytraceLoop() {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            NetworkSettings.Culling cfg = this.cullingConfig;
            ExecutorService pool = this.workers;
            if (cfg == null || !cfg.enabled() || pool == null) {
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException ignored) {
                    break;
                }
                continue;
            }
            int ups = Math.max(1, cfg.updatesPerSecond());
            long periodMs = Math.max(1L, 1000L / ups);
            long startMs = System.currentTimeMillis();

            List<CompletableFuture<Void>> futures = new ArrayList<>(viewers.size());
            for (Viewer viewer : viewers.values()) {
                futures.add(CompletableFuture.runAsync(() -> processViewer(viewer, cfg), pool));
            }
            try {
                for (CompletableFuture<Void> future : futures) {
                    if (!running.get()) break;
                    future.join();
                }
            } catch (Throwable error) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "MLC 实体遮挡计算异常", error);
            }

            long elapsed = System.currentTimeMillis() - startMs;
            long delay = Math.max(1L, periodMs - elapsed);
            lastElapsedMs = elapsed;
            lastDelayMs = delay;
            try {
                Thread.sleep(delay);
            } catch (InterruptedException ignored) {
                break;
            }
        }
    }

    private void processViewer(Viewer viewer, NetworkSettings.Culling cfg) {
        if (!viewer.player.isOnline()) return;
        ServerPlayer sp = viewer.nmsPlayer;
        if (viewer.player.getGameMode() == GameMode.SPECTATOR || viewer.player.hasPermission("mlc.network.culling.disable")) {
            if (viewer.hiddenCount.get() > 0) {
                Bukkit.getScheduler().runTask(plugin, () -> clearCulling(viewer.player));
            }
            return;
        }
        if (viewer.tracked.isEmpty()) {
            viewer.shouldCull = cfg.threshold() < 0;
            return;
        }

        ServerLevel level = sp.level();
        Vec3 eye = sp.getEyePosition();
        Vec3 predictedEye = cfg.predictMovement() ? predictEye(sp) : null;

        int viewDist = Math.max(2, viewer.player.getSendViewDistance() + 1);
        double maxChunkDistSq = square(viewDist << 4) * 2.0;
        double forceVisibleSq = square(cfg.visible());
        double maxDistSq = square(cfg.distance());
        boolean shouldCull = viewer.shouldCull;
        boolean fast = cfg.fastRaytrace();
        var excluded = cfg.excluded();

        List<Integer> removals = null;
        List<TrackedEntity> farEntities = null;
        List<TrackedEntity> reverses = null;
        int ticked = 0;

        for (TrackedEntity te : viewer.tracked.values()) {
            net.minecraft.world.entity.Entity nms = te.nmsEntity;
            if (nms.isRemoved()) {
                if (removals == null) removals = new ArrayList<>();
                removals.add(te.entityId);
                continue;
            }
            if (nms.level() != level) {
                if (farEntities == null) farEntities = new ArrayList<>();
                farEntities.add(te);
                continue;
            }
            double dx = eye.x - nms.getX();
            double dy = eye.y - nms.getY();
            double dz = eye.z - nms.getZ();
            double xzSq = dx * dx + dz * dz;
            if (xzSq > maxChunkDistSq) {
                if (farEntities == null) farEntities = new ArrayList<>();
                farEntities.add(te);
                continue;
            }

            ticked++;
            double distSq = xzSq + dy * dy;
            boolean wantCull;
            if (!shouldCull
                    || te.ownerHook
                    || distSq <= forceVisibleSq
                    || distSq > maxDistSq
                    || nms.isCurrentlyGlowing()
                    || te.bukkitEntity instanceof Firework
                    || excluded.contains(te.bukkitEntity.getType())) {
                wantCull = false;
            } else {
                wantCull = isOccluded(eye, predictedEye, nms.getBoundingBox(), level, fast);
            }

            if (wantCull != te.hiddenByCulling) {
                te.hiddenByCulling = wantCull;
                if (reverses == null) reverses = new ArrayList<>();
                reverses.add(te);
            }
        }

        viewer.shouldCull = cfg.threshold() < 0 || ticked >= cfg.threshold();

        if (removals != null || farEntities != null || reverses != null) {
            List<Integer> finalRemovals = removals;
            List<TrackedEntity> finalFar = farEntities;
            List<TrackedEntity> finalReverses = reverses;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (viewers.get(viewer.playerId) != viewer || !viewer.player.isOnline()) return;
                boolean serverRunning = MinecraftServer.getServer().isRunning();
                if (finalRemovals != null) {
                    for (int id : finalRemovals) {
                        TrackedEntity removed = viewer.tracked.remove(id);
                        if (removed != null && removed.appliedHidden) {
                            removed.appliedHidden = false;
                            viewer.hiddenCount.decrementAndGet();
                        }
                    }
                }
                if (finalFar != null) {
                    for (TrackedEntity far : finalFar) {
                        viewer.tracked.remove(far.entityId);
                        if (far.appliedHidden) {
                            far.appliedHidden = false;
                            viewer.hiddenCount.decrementAndGet();
                            if (serverRunning && far.bukkitEntity.isValid()) {
                                viewer.player.showEntity(plugin, far.bukkitEntity);
                            }
                        }
                    }
                }
                if (finalReverses != null) {
                    for (TrackedEntity te : finalReverses) {
                        if (te.bukkitEntity.isValid() && te.bukkitEntity.getWorld() == viewer.player.getWorld()) {
                            applyVisibility(viewer, te, serverRunning);
                        }
                    }
                }
            });
        }
    }

    private void applyVisibility(Viewer viewer, TrackedEntity te, boolean serverRunning) {
        boolean wantHidden = te.hiddenByCulling || te.hiddenByAfk;
        if (wantHidden == te.appliedHidden) return;
        if (wantHidden) {
            te.appliedHidden = true;
            viewer.hiddenCount.incrementAndGet();
            viewer.player.hideEntity(plugin, te.bukkitEntity);
        } else {
            te.appliedHidden = false;
            viewer.hiddenCount.decrementAndGet();
            if (serverRunning && te.bukkitEntity.isValid()) {
                viewer.player.showEntity(plugin, te.bukkitEntity);
            }
        }
    }

    private static Vec3 predictEye(ServerPlayer player) {
        Vec3 velocity = player.getDeltaMovement().add(player.getKnownMovement());
        if (velocity.lengthSqr() < 0.06) return null;
        double x = player.getX();
        double y = player.getEyeY();
        double z = player.getZ();
        double vx = velocity.x;
        double vy = velocity.y;
        double vz = velocity.z;
        for (int i = 0; i < 2; i++) {
            x += vx;
            y += vy;
            z += vz;
            vx *= 0.91f;
            vy *= 0.98f;
            vz *= 0.91f;
        }
        return new Vec3(x, y, z);
    }

    private static boolean isOccluded(Vec3 eye, Vec3 predictedEye, AABB aabb, ServerLevel level, boolean fast) {
        List<Vec3> vertices = visibleCorners(eye, aabb);
        for (Vec3 vertex : vertices) {
            if (!raytraceWorld(eye, vertex, level, fast)) return false;
        }
        if (predictedEye != null) {
            for (Vec3 vertex : vertices) {
                if (!raytraceWorld(predictedEye, vertex, level, fast)) return false;
            }
        }
        return true;
    }

    private static List<Vec3> visibleCorners(Vec3 from, AABB aabb) {
        if (aabb.getXsize() <= 0.25 && aabb.getYsize() <= 0.25 && aabb.getZsize() <= 0.25) {
            return List.of(aabb.getCenter());
        }
        boolean xMin = Math.abs(from.x - aabb.minX) < Math.abs(from.x - aabb.maxX);
        boolean yMin = Math.abs(from.y - aabb.minY) < Math.abs(from.y - aabb.maxY);
        boolean zMin = Math.abs(from.z - aabb.minZ) < Math.abs(from.z - aabb.maxZ);
        double nx = xMin ? aabb.minX : aabb.maxX;
        double ny = yMin ? aabb.minY : aabb.maxY;
        double nz = zMin ? aabb.minZ : aabb.maxZ;
        double fx = xMin ? aabb.maxX : aabb.minX;
        double fy = yMin ? aabb.maxY : aabb.minY;
        double fz = zMin ? aabb.maxZ : aabb.minZ;
        return List.of(
            new Vec3(nx, ny, nz),
            new Vec3(fx, ny, nz),
            new Vec3(nx, fy, nz),
            new Vec3(nx, ny, fz),
            new Vec3(fx, fy, nz),
            new Vec3(fx, ny, fz),
            new Vec3(nx, fy, fz)
        );
    }

    static List<Vector> visibleCorners(Vector from, BoundingBox box) {
        if (box.getWidthX() <= 0.25 && box.getHeight() <= 0.25 && box.getWidthZ() <= 0.25) {
            return List.of(box.getCenter());
        }
        boolean xMin = Math.abs(from.getX() - box.getMinX()) < Math.abs(from.getX() - box.getMaxX());
        boolean yMin = Math.abs(from.getY() - box.getMinY()) < Math.abs(from.getY() - box.getMaxY());
        boolean zMin = Math.abs(from.getZ() - box.getMinZ()) < Math.abs(from.getZ() - box.getMaxZ());
        double nx = xMin ? box.getMinX() : box.getMaxX();
        double ny = yMin ? box.getMinY() : box.getMaxY();
        double nz = zMin ? box.getMinZ() : box.getMaxZ();
        double fx = xMin ? box.getMaxX() : box.getMinX();
        double fy = yMin ? box.getMaxY() : box.getMinY();
        double fz = zMin ? box.getMaxZ() : box.getMinZ();
        return List.of(
            new Vector(nx, ny, nz),
            new Vector(fx, ny, nz),
            new Vector(nx, fy, nz),
            new Vector(nx, ny, fz),
            new Vector(fx, fy, nz),
            new Vector(fx, ny, fz),
            new Vector(nx, fy, fz)
        );
    }

    private static boolean raytraceWorld(Vec3 from, Vec3 to, Level level, boolean fast) {
        return fast ? stepRaytraceWorld(from, to, level) : ddaRaytraceWorld(from, to, level);
    }

    private static boolean stepRaytraceWorld(Vec3 from, Vec3 to, Level level) {
        double stepX = to.x - from.x;
        double stepY = to.y - from.y;
        double stepZ = to.z - from.z;
        double length = Math.sqrt(stepX * stepX + stepY * stepY + stepZ * stepZ);
        if (length < 1.0) return false;
        stepX /= length;
        stepY /= length;
        stepZ /= length;

        double x = from.x;
        double y = from.y;
        double z = from.z;

        LevelChunkSection[] chunkSections = EMPTY_SECTIONS;
        PalettedContainer<BlockState> section = null;
        int lastChunkX = Integer.MIN_VALUE;
        int lastChunkY = Integer.MIN_VALUE;
        int lastChunkZ = Integer.MIN_VALUE;
        int minSection = level.getMinY() >> 4;

        int steps = (int) length;
        for (int i = 0; i < steps; i++) {
            x += stepX;
            y += stepY;
            z += stepZ;
            int currX = floorI(x);
            int currY = floorI(y);
            int currZ = floorI(z);
            int newChunkX = currX >> 4;
            int newChunkY = currY >> 4;
            int newChunkZ = currZ >> 4;
            int chunkDiff = (newChunkX ^ lastChunkX) | (newChunkZ ^ lastChunkZ);
            int sectionDiff = newChunkY ^ lastChunkY;
            if ((chunkDiff | sectionDiff) != 0) {
                if (chunkDiff != 0) {
                    LevelChunk chunk = level.getChunkIfLoaded(newChunkX, newChunkZ);
                    if (chunk == null) return true;
                    chunkSections = chunk.getSections();
                }
                int sectionIndex = newChunkY - minSection;
                section = sectionIndex >= 0 && sectionIndex < chunkSections.length ? chunkSections[sectionIndex].getStates() : null;
                lastChunkX = newChunkX;
                lastChunkY = newChunkY;
                lastChunkZ = newChunkZ;
            }
            if (section != null) {
                BlockState state = section.get((currX & 15) | ((currZ & 15) << 4) | ((currY & 15) << 8));
                if (ChunkEdges.blocksView(state)) return true;
            }
        }
        return false;
    }

    private static boolean ddaRaytraceWorld(Vec3 from, Vec3 to, Level level) {
        double adjX = COLLISION_EPSILON * (from.x - to.x);
        double adjY = COLLISION_EPSILON * (from.y - to.y);
        double adjZ = COLLISION_EPSILON * (from.z - to.z);
        if (adjX == 0.0 && adjY == 0.0 && adjZ == 0.0) return false;

        double toXAdj = to.x - adjX;
        double toYAdj = to.y - adjY;
        double toZAdj = to.z - adjZ;
        double fromXAdj = from.x + adjX;
        double fromYAdj = from.y + adjY;
        double fromZAdj = from.z + adjZ;

        int currX = floorI(fromXAdj);
        int currY = floorI(fromYAdj);
        int currZ = floorI(fromZAdj);

        double diffX = toXAdj - fromXAdj;
        double diffY = toYAdj - fromYAdj;
        double diffZ = toZAdj - fromZAdj;

        double dxDouble = Math.signum(diffX);
        double dyDouble = Math.signum(diffY);
        double dzDouble = Math.signum(diffZ);

        int dx = (int) dxDouble;
        int dy = (int) dyDouble;
        int dz = (int) dzDouble;

        double normDiffX = diffX == 0.0 ? Double.MAX_VALUE : dxDouble / diffX;
        double normDiffY = diffY == 0.0 ? Double.MAX_VALUE : dyDouble / diffY;
        double normDiffZ = diffZ == 0.0 ? Double.MAX_VALUE : dzDouble / diffZ;

        double normCurrX = diffX == 0.0 ? Double.MAX_VALUE : normDiffX * (diffX > 0.0 ? 1.0 - frac(fromXAdj) : frac(fromXAdj));
        double normCurrY = diffY == 0.0 ? Double.MAX_VALUE : normDiffY * (diffY > 0.0 ? 1.0 - frac(fromYAdj) : frac(fromYAdj));
        double normCurrZ = diffZ == 0.0 ? Double.MAX_VALUE : normDiffZ * (diffZ > 0.0 ? 1.0 - frac(fromZAdj) : frac(fromZAdj));

        LevelChunkSection[] chunkSections = EMPTY_SECTIONS;
        PalettedContainer<BlockState> section = null;
        int lastChunkX = Integer.MIN_VALUE;
        int lastChunkY = Integer.MIN_VALUE;
        int lastChunkZ = Integer.MIN_VALUE;
        int minSection = level.getMinY() >> 4;

        while (true) {
            int newChunkX = currX >> 4;
            int newChunkY = currY >> 4;
            int newChunkZ = currZ >> 4;
            int chunkDiff = (newChunkX ^ lastChunkX) | (newChunkZ ^ lastChunkZ);
            int sectionDiff = newChunkY ^ lastChunkY;
            if ((chunkDiff | sectionDiff) != 0) {
                if (chunkDiff != 0) {
                    LevelChunk chunk = level.getChunkIfLoaded(newChunkX, newChunkZ);
                    if (chunk == null) return true;
                    chunkSections = chunk.getSections();
                }
                int sectionIndex = newChunkY - minSection;
                section = sectionIndex >= 0 && sectionIndex < chunkSections.length ? chunkSections[sectionIndex].getStates() : null;
                lastChunkX = newChunkX;
                lastChunkY = newChunkY;
                lastChunkZ = newChunkZ;
            }
            if (section != null) {
                BlockState state = section.get((currX & 15) | ((currZ & 15) << 4) | ((currY & 15) << 8));
                if (ChunkEdges.blocksView(state)) return true;
            }
            if (normCurrX > 1.0 && normCurrY > 1.0 && normCurrZ > 1.0) return false;

            if (normCurrX < normCurrY) {
                if (normCurrX < normCurrZ) {
                    currX += dx;
                    normCurrX += normDiffX;
                } else {
                    currZ += dz;
                    normCurrZ += normDiffZ;
                }
            } else if (normCurrY < normCurrZ) {
                currY += dy;
                normCurrY += normDiffY;
            } else {
                currZ += dz;
                normCurrZ += normDiffZ;
            }
        }
    }

    static boolean stepRaytrace(Vector from, Vector to, BlockOccludeLookup lookup) {
        double stepX = to.getX() - from.getX();
        double stepY = to.getY() - from.getY();
        double stepZ = to.getZ() - from.getZ();
        double length = Math.sqrt(stepX * stepX + stepY * stepY + stepZ * stepZ);
        if (length < 1.0) return false;
        stepX /= length;
        stepY /= length;
        stepZ /= length;

        double x = from.getX();
        double y = from.getY();
        double z = from.getZ();
        int steps = (int) length;
        for (int i = 0; i < steps; i++) {
            x += stepX;
            y += stepY;
            z += stepZ;
            if (lookup.isOccluding(floorI(x), floorI(y), floorI(z))) return true;
        }
        return false;
    }

    static boolean ddaRaytrace(Vector from, Vector to, BlockOccludeLookup lookup) {
        double adjX = COLLISION_EPSILON * (from.getX() - to.getX());
        double adjY = COLLISION_EPSILON * (from.getY() - to.getY());
        double adjZ = COLLISION_EPSILON * (from.getZ() - to.getZ());
        if (adjX == 0.0 && adjY == 0.0 && adjZ == 0.0) return false;

        double toXAdj = to.getX() - adjX;
        double toYAdj = to.getY() - adjY;
        double toZAdj = to.getZ() - adjZ;
        double fromXAdj = from.getX() + adjX;
        double fromYAdj = from.getY() + adjY;
        double fromZAdj = from.getZ() + adjZ;

        int currX = floorI(fromXAdj);
        int currY = floorI(fromYAdj);
        int currZ = floorI(fromZAdj);

        double diffX = toXAdj - fromXAdj;
        double diffY = toYAdj - fromYAdj;
        double diffZ = toZAdj - fromZAdj;

        double dxDouble = Math.signum(diffX);
        double dyDouble = Math.signum(diffY);
        double dzDouble = Math.signum(diffZ);

        int dx = (int) dxDouble;
        int dy = (int) dyDouble;
        int dz = (int) dzDouble;

        double normDiffX = diffX == 0.0 ? Double.MAX_VALUE : dxDouble / diffX;
        double normDiffY = diffY == 0.0 ? Double.MAX_VALUE : dyDouble / diffY;
        double normDiffZ = diffZ == 0.0 ? Double.MAX_VALUE : dzDouble / diffZ;

        double normCurrX = diffX == 0.0 ? Double.MAX_VALUE : normDiffX * (diffX > 0.0 ? 1.0 - frac(fromXAdj) : frac(fromXAdj));
        double normCurrY = diffY == 0.0 ? Double.MAX_VALUE : normDiffY * (diffY > 0.0 ? 1.0 - frac(fromYAdj) : frac(fromYAdj));
        double normCurrZ = diffZ == 0.0 ? Double.MAX_VALUE : normDiffZ * (diffZ > 0.0 ? 1.0 - frac(fromZAdj) : frac(fromZAdj));

        while (true) {
            if (lookup.isOccluding(currX, currY, currZ)) return true;
            if (normCurrX > 1.0 && normCurrY > 1.0 && normCurrZ > 1.0) return false;

            if (normCurrX < normCurrY) {
                if (normCurrX < normCurrZ) {
                    currX += dx;
                    normCurrX += normDiffX;
                } else {
                    currZ += dz;
                    normCurrZ += normDiffZ;
                }
            } else if (normCurrY < normCurrZ) {
                currY += dy;
                normCurrY += normDiffY;
            } else {
                currZ += dz;
                normCurrZ += normDiffZ;
            }
        }
    }

    private static boolean isOwnerHook(Player player, Entity entity) {
        return entity instanceof FishHook hook && player.equals(hook.getShooter());
    }

    private static int floorI(double value) {
        int i = (int) value;
        return value < i ? i - 1 : i;
    }

    private static double frac(double value) {
        return value - floorI(value);
    }

    private static double square(double value) {
        return value * value;
    }
}
