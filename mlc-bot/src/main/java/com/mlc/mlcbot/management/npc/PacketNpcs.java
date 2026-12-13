package com.mlc.mlcbot.management.npc;

import com.mlc.mlcbot.NpcInteractEvent;
import com.mlc.mlcbot.nms.BotSkin;

import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import com.mlc.mlcbot.data.NpcData.Motion;
import com.mlc.mlcbot.data.NpcData.Npc;
import com.mlc.mlcbot.navigation.BotNavigator;
import com.mlc.mlcbot.navigation.BotNavigator.Cell;
import com.mlc.mlcbot.navigation.BotNavigator.RouteSearch;
import com.mlc.mlcbot.nms.PacketNpcVisual;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import com.mlc.mlcbot.management.DemandTicker;
import org.bukkit.util.Vector;

final class PacketNpcs implements Listener, AutoCloseable {
    private static final int VIEW_RANGE = 48;
    private static final int VIEW_CHUNKS = (VIEW_RANGE + 15) / 16;
    private static final int SHOWS_PER_REFRESH = 128;
    private static final int SHOWS_PER_VIEWER = 48;
    private static final int SEARCHES_PER_TICK = 8;
    private static final int NODES_PER_SEARCH_TICK = 24;
    private static final int MAX_CACHED_LEGS = 2048;
    private static final int MAX_CACHED_STEPS = 65_536;
    private static final int RETRY_DELAY = 40;
    private static final double WALK_SPEED = 0.18;

    private final Map<String, Actor> actors = new HashMap<>();
    private final Map<UUID, Map<Long, Set<Actor>>> chunkIndex = new HashMap<>();
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private final Map<Integer, Actor> entityIds = new HashMap<>();
    private final Set<Actor> patrolling = new HashSet<>();
    private final Set<Actor> dirty = new HashSet<>();
    private final ArrayDeque<Actor> searchQueue = new ArrayDeque<>();
    private final LinkedHashMap<Leg, List<Cell>> cachedLegs = new LinkedHashMap<>(16, 0.75f, true);
    private final DemandTicker ticker;
    private long tick;
    private int cachedSteps;
    private int firstViewer;

    PacketNpcs(JavaPlugin plugin) {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        ticker = new DemandTicker(plugin, this::tick);
    }

    void apply(String key, Npc definition) {
        if (!definition.enabled()) {
            remove(key);
            return;
        }
        Actor actor = actors.get(key);
        if (actor == null) {
            actor = new Actor(definition);
            actors.put(key, actor);
            addToChunk(actor);
            ticker.setActive(true);
            return;
        }
        Npc previous = actor.definition;
        actor.definition = definition;
        if (!previous.skin().equals(definition.skin())) {
            forgetVisual(actor);
            for (Viewer viewer : List.copyOf(actor.watchers.values())) show(actor, viewer);
        }
        if (previous.motion() != definition.motion() || !previous.waypoints().equals(definition.waypoints())) {
            resetRoute(actor);
        }
    }

    void remove(String key) {
        Actor actor = actors.remove(key);
        if (actor == null) return;
        if (actors.isEmpty()) {
            ticker.setActive(false);
            viewers.clear();
            firstViewer = 0;
        }
        removeFromChunk(actor);
        forgetVisual(actor);
        for (Viewer viewer : actor.watchers.values()) viewer.shown.remove(actor);
        actor.watchers.clear();
        patrolling.remove(actor);
        dirty.remove(actor);
        searchQueue.remove(actor);
    }

    void restart(String key) {
        Actor actor = actors.get(key);
        if (actor != null) resetRoute(actor);
    }

    private void forgetVisual(Actor actor) {
        if (actor.visual == null) return;
        for (Viewer viewer : actor.watchers.values()) actor.visual.hide(viewer.player);
        entityIds.remove(actor.visual.id());
        actor.visual = null;
    }

    private void tick() {
        tick++;
        if (tick % 5 == 0) {
            List<? extends Player> online = List.copyOf(Bukkit.getOnlinePlayers());
            int remaining = SHOWS_PER_REFRESH;
            for (int i = 0; i < online.size(); i++) {
                Player player = online.get((firstViewer + i) % online.size());
                remaining -= refresh(player, Math.min(SHOWS_PER_VIEWER, remaining));
            }
            firstViewer = online.isEmpty() ? 0 : (firstViewer + 1) % online.size();
        }
        advanceSearches();
        for (var iterator = patrolling.iterator(); iterator.hasNext();) {
            Actor actor = iterator.next();
            if (!advance(actor)) iterator.remove();
        }
        if (tick % 2 == 0) {
            for (Actor actor : dirty) {
                if (actor.visual != null) {
                    actor.visual.move(actor.watchers.values().stream().map(viewer -> viewer.player).toList(), actor.at);
                }
            }
            dirty.clear();
        }
    }

    private int refresh(Player player, int budget) {
        Viewer viewer = viewers.computeIfAbsent(player.getUniqueId(), ignored -> new Viewer(player));
        Location eye = player.getLocation();
        Map<Long, Set<Actor>> world = chunkIndex.get(player.getWorld().getUID());
        for (var iterator = viewer.shown.iterator(); iterator.hasNext();) {
            Actor actor = iterator.next();
            if (!visible(player, eye, actor)) {
                iterator.remove();
                hide(actor, viewer, true);
            }
        }
        if (world == null || budget == 0) return 0;
        int shown = 0;
        int cx = eye.getBlockX() >> 4, cz = eye.getBlockZ() >> 4;
        for (int x = cx - VIEW_CHUNKS; x <= cx + VIEW_CHUNKS; x++) {
            for (int z = cz - VIEW_CHUNKS; z <= cz + VIEW_CHUNKS; z++) {
                Set<Actor> candidates = world.get(Chunk.getChunkKey(x, z));
                if (candidates == null) continue;
                for (Actor actor : candidates) {
                    if (!viewer.shown.contains(actor) && visible(player, eye, actor)) {
                        show(actor, viewer);
                        if (++shown == budget) return shown;
                    }
                }
            }
        }
        return shown;
    }

    private static boolean visible(Player player, Location observer, Actor actor) {
        if (!player.getWorld().getUID().equals(actor.world)
                || !player.isChunkSent(actor.chunk)) return false;
        double dx = observer.getX() - actor.at.getX();
        double dy = observer.getY() - actor.at.getY();
        double dz = observer.getZ() - actor.at.getZ();
        return dx * dx + dy * dy + dz * dz <= VIEW_RANGE * VIEW_RANGE;
    }

    private void show(Actor actor, Viewer viewer) {
        if (actor.visual == null) {
            actor.visual = new PacketNpcVisual(viewer.player.getWorld(), actor.definition.name(), new BotSkin(actor.definition.skin().texture(), actor.definition.skin().signature()));
            entityIds.put(actor.visual.id(), actor);
        }
        actor.visual.show(viewer.player, actor.at);
        viewer.shown.add(actor);
        actor.watchers.put(viewer.player.getUniqueId(), viewer);
        if (actor.hasRoute()) patrolling.add(actor);
    }

    private void hide(Actor actor, Viewer viewer, boolean send) {
        if (send && actor.visual != null && viewer.player.isOnline()) actor.visual.hide(viewer.player);
        actor.watchers.remove(viewer.player.getUniqueId());
        if (actor.watchers.isEmpty()) {
            patrolling.remove(actor);
            dirty.remove(actor);
            actor.search = null;
            actor.pending = null;
        }
    }

    private void resetRoute(Actor actor) {
        actor.waypoint = 0;
        actor.resetLeg();
        actor.retryAt = 0;
        if (actor.hasRoute() && !actor.watchers.isEmpty()) patrolling.add(actor);
        else patrolling.remove(actor);
    }

    private boolean advance(Actor actor) {
        if (!actor.hasRoute()) return false;
        if (actor.step != null) {
            moveStep(actor);
            return true;
        }
        if (actor.pending != null || tick < actor.retryAt) return true;
        Cell goal = actor.goal();
        Cell from = Cell.at(actor.at);
        if (actor.at.getX() == goal.x() + 0.5 && actor.at.getY() == goal.y() && actor.at.getZ() == goal.z() + 0.5) {
            actor.resetLeg();
            actor.waypoint++;
            if (actor.definition.motion() == Motion.LOOP && actor.waypoint == actor.definition.waypoints().size()) {
                actor.waypoint = 0;
            }
            return actor.hasRoute();
        }
        if (!actor.hasPath()) {
            Leg leg = new Leg(actor.world, from, goal);
            List<Cell> path = from.equals(goal) ? List.of(goal) : cachedLegs.get(leg);
            if (path == null) {
                actor.pending = leg;
                if (!actor.queued) {
                    actor.queued = true;
                    searchQueue.addLast(actor);
                }
                return true;
            }
            actor.usePath(leg, path);
        }
        World world = Bukkit.getWorld(actor.world);
        Cell next = actor.path.get(actor.pathIndex);
        if (world == null || !BotNavigator.canTraverse(world, from, next)) {
            List<Cell> invalid = cachedLegs.remove(actor.leg);
            if (invalid != null) cachedSteps -= invalid.size();
            actor.resetLeg();
            actor.retryAt = tick + RETRY_DELAY;
            return true;
        }
        actor.step = new Step(actor.at, next);
        moveStep(actor);
        return true;
    }

    private void moveStep(Actor actor) {
        Step step = actor.step;
        step.elapsed++;
        double fraction = Math.min(1, (double) step.elapsed / step.duration);
        double vertical = step.dy > 0 ? Math.sqrt(fraction) : fraction * fraction;
        actor.at.setX(step.x + step.dx * fraction);
        actor.at.setY(step.y + step.dy * vertical);
        actor.at.setZ(step.z + step.dz * fraction);
        actor.at.setYaw(step.yaw);
        actor.at.setPitch(0);
        long chunk = Chunk.getChunkKey(actor.at);
        if (actor.chunk != chunk) {
            removeFromChunk(actor);
            actor.chunk = chunk;
            addToChunk(actor);
        }
        dirty.add(actor);
        if (step.elapsed == step.duration) {
            actor.step = null;
            actor.pathIndex++;
        }
    }

    private void advanceSearches() {
        // A shared budget bounds total work, with pending actors taking turns.
        int jobs = Math.min(searchQueue.size(), SEARCHES_PER_TICK);
        for (int i = 0; i < jobs; i++) {
            Actor actor = searchQueue.removeFirst();
            actor.queued = false;
            Leg leg = actor.pending;
            if (leg == null || actor.watchers.isEmpty()) continue;
            List<Cell> path = cachedLegs.get(leg);
            if (path == null) {
                World world = Bukkit.getWorld(leg.world());
                if (world == null) {
                    actor.resetLeg();
                    continue;
                }
                if (actor.search == null) actor.search = BotNavigator.planRoute(world, leg.from(), leg.to());
                path = actor.search.advance(NODES_PER_SEARCH_TICK);
                if (path == null) {
                    actor.queued = true;
                    searchQueue.addLast(actor);
                    continue;
                }
                if (!path.isEmpty()) cache(leg, path);
            }
            actor.resetLeg();
            if (path.isEmpty()) actor.retryAt = tick + RETRY_DELAY;
            else actor.usePath(leg, path);
        }
    }

    private void cache(Leg leg, List<Cell> path) {
        cachedLegs.put(leg, path);
        cachedSteps += path.size();
        while (cachedLegs.size() > MAX_CACHED_LEGS || cachedSteps > MAX_CACHED_STEPS) {
            cachedSteps -= cachedLegs.pollFirstEntry().getValue().size();
        }
    }

    private void addToChunk(Actor actor) {
        chunkIndex.computeIfAbsent(actor.world, ignored -> new HashMap<>())
                .computeIfAbsent(actor.chunk, ignored -> new HashSet<>()).add(actor);
    }

    private void removeFromChunk(Actor actor) {
        Map<Long, Set<Actor>> world = chunkIndex.get(actor.world);
        Set<Actor> chunk = world.get(actor.chunk);
        chunk.remove(actor);
        if (chunk.isEmpty()) world.remove(actor.chunk);
        if (world.isEmpty()) chunkIndex.remove(actor.world);
    }

    private void forgetViewer(Player player, boolean send) {
        Viewer viewer = viewers.remove(player.getUniqueId());
        if (viewer != null) for (Actor actor : viewer.shown) hide(actor, viewer, send);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { forgetViewer(event.getPlayer(), false); }
    @EventHandler public void onWorldChange(PlayerChangedWorldEvent event) { forgetViewer(event.getPlayer(), false); }
    @EventHandler public void onRespawn(PlayerRespawnEvent event) { forgetViewer(event.getPlayer(), true); }

    @EventHandler
    public void onUse(PlayerUseUnknownEntityEvent event) {
        if (event.isAttack() || event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        Viewer viewer = viewers.get(player.getUniqueId());
        Actor actor = entityIds.get(event.getEntityId());
        if (viewer == null || actor == null || !viewer.shown.contains(actor) || viewer.lastClick == tick) return;
        Location eye = player.getEyeLocation();
        if (!visible(player, eye, actor)) return;
        Location at = actor.at.clone();
        at.setWorld(player.getWorld());
        Vector offset = at.toVector().add(new Vector(0, 0.9, 0)).subtract(eye.toVector());
        var range = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        double reach = (range == null ? 3 : range.getValue()) + 0.3;
        double distance = offset.length();
        if (distance > reach || distance < 1.0e-6 || player.getWorld().rayTraceBlocks(
                eye, offset.normalize(), distance, FluidCollisionMode.NEVER, true) != null) return;
        viewer.lastClick = tick;
        Bukkit.getPluginManager().callEvent(new NpcInteractEvent(player, actor.definition.name(), at));
    }

    @Override
    public void close() {
        ticker.close();
        HandlerList.unregisterAll(this);
        for (String key : List.copyOf(actors.keySet())) remove(key);
        viewers.clear();
        cachedLegs.clear();
    }

    private record Leg(UUID world, Cell from, Cell to) { }

    private static final class Viewer {
        final Player player;
        final Set<Actor> shown = new HashSet<>();
        long lastClick = -1;
        Viewer(Player player) { this.player = player; }
    }

    private static final class Actor {
        Npc definition;
        final UUID world;
        final Location at;
        final Map<UUID, Viewer> watchers = new HashMap<>();
        long chunk;
        PacketNpcVisual visual;
        int waypoint;
        Leg leg;
        List<Cell> path = List.of();
        int pathIndex;
        Step step;
        Leg pending;
        RouteSearch search;
        boolean queued;
        long retryAt;

        Actor(Npc definition) {
            this.definition = definition;
            world = definition.spawn().world();
            at = definition.spawn().in(null);
            chunk = Chunk.getChunkKey(at);
        }

        boolean hasRoute() {
            return definition.motion() != Motion.STOPPED && waypoint < definition.waypoints().size();
        }

        Cell goal() {
            var point = definition.waypoints().get(waypoint);
            return new Cell((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z()));
        }

        boolean hasPath() { return pathIndex < path.size(); }

        void resetLeg() {
            path = List.of();
            pathIndex = 0;
            pending = null;
            search = null;
            step = null;
        }

        void usePath(Leg leg, List<Cell> path) {
            this.leg = leg;
            this.path = path;
            pathIndex = 0;
        }
    }

    private static final class Step {
        final double x, y, z, dx, dy, dz;
        final float yaw;
        final int duration;
        int elapsed;

        Step(Location from, Cell to) {
            x = from.getX();
            y = from.getY();
            z = from.getZ();
            dx = to.x() + 0.5 - x;
            dy = to.y() - y;
            dz = to.z() + 0.5 - z;
            double horizontal = Math.hypot(dx, dz);
            yaw = horizontal < 1.0e-6 ? from.getYaw() : (float) Math.toDegrees(Math.atan2(-dx, dz));
            duration = Math.max(1, (int) Math.ceil(Math.max(horizontal, Math.abs(dy) * 0.5) / WALK_SPEED));
        }
    }
}
