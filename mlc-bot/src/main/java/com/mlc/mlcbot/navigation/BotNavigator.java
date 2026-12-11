// Standalone adaptation of Citizens2 AStarNavigationStrategy's incremental planner and waypoint follower.
// Licensed under OSL-3.0; see META-INF/mlc-bot/CITIZENS-LICENSE.txt.
package com.mlc.mlcbot.navigation;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.mlc.mlcbot.navigation.baritone.ActionCosts;
import com.mlc.mlcbot.navigation.baritone.BinaryHeapOpenSet;
import com.mlc.mlcbot.navigation.baritone.PathNode;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

/** Bounded main-thread A*: loaded chunks only, one-block jumps and up to three-block drops. */
public final class BotNavigator {
    private static final int BUDGET_PER_TICK = 96;
    private static final int MAX_VISITED = 2048;
    private static final int RANGE = 24;
    private static final int[][] DIRECTIONS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };
    private static final int[] VERTICAL_STEPS = {0, 1, -1, -2, -3};
    public enum Action { WALK, CLIMB, SWIM, PARKOUR, MINE, BRIDGE, PILLAR }
    private final ArrayDeque<Cell> path = new ArrayDeque<>();
    private final Map<Cell, Action> pathActions = new HashMap<>();
    public record ActionKey(Cell cell, Action action) { }
    private final Map<ActionKey, Long> rejectedActions = new HashMap<>();
    private java.util.UUID currentWorld;
    private final boolean allowWorldActions;
    private Search search;
    private Cell destination;
    private long nextRepath;
    private final Terrain terrain;
    private final int goalToleranceSquared;
    private final boolean allowParkour;

    public BotNavigator() { this(null, false, false, false); }
    public BotNavigator(boolean exactDestination) { this(null, exactDestination, false, false); }
    public BotNavigator(boolean exactDestination, boolean allowParkour) { this(null, exactDestination, allowParkour, false); }
    public BotNavigator(boolean exactDestination, boolean allowParkour, boolean allowWorldActions) { this(null, exactDestination, allowParkour, allowWorldActions); }
    BotNavigator(Terrain terrain) { this(terrain, false, false, false); }
    BotNavigator(Terrain terrain, boolean exactDestination) { this(terrain, exactDestination, false, false); }
    BotNavigator(Terrain terrain, boolean exactDestination, boolean allowParkour) { this(terrain, exactDestination, allowParkour, false); }
    BotNavigator(Terrain terrain, boolean exactDestination, boolean allowParkour, boolean allowWorldActions) {
        this.terrain = terrain; this.allowParkour = allowParkour; this.allowWorldActions = allowWorldActions;
        goalToleranceSquared = exactDestination ? 0 : 1;
    }

    interface Terrain {
        boolean canStand(int x, int y, int z);
        boolean passable(int x, int y, int z);
        default double walkCost(int x, int y, int z) { return ActionCosts.WALK_ONE_BLOCK_COST; }
        default boolean climbable(int x, int y, int z) { return false; }
        default boolean water(int x, int y, int z) { return false; }
        default boolean safeGap(int x, int y, int z) { return false; }
        default boolean diggable(int x, int y, int z) { return false; }
        default boolean placeable(int x, int y, int z) { return false; }
        default boolean supported(int x, int y, int z) { return canStand(x, y, z); }
        default boolean safeOverhead(int x, int y, int z) { return true; }
    }

    private static Terrain worldTerrain(World world) {
        return new Terrain() {
            public boolean canStand(int x, int y, int z) { return standable(world, new Cell(x, y, z)); }
            public boolean safeOverhead(int x, int y, int z) {
                if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) return false;
                Material type = world.getBlockAt(x, y, z).getType();
                String name = type.name();
                return type != Material.SAND && type != Material.RED_SAND && type != Material.GRAVEL && type != Material.ANVIL
                        && !name.endsWith("_CONCRETE_POWDER") && !name.endsWith("_ANVIL");
            }
            public boolean supported(int x, int y, int z) {
                return y > world.getMinHeight() && y < world.getMaxHeight() && world.isChunkLoaded(x >> 4, z >> 4)
                        && world.getBlockAt(x, y - 1, z).getType().isSolid();
            }
            public boolean diggable(int x, int y, int z) {
                if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) return false;
                return BlockTraversalPolicy.canMine(world.getBlockAt(x, y, z).getType());
            }
            public boolean placeable(int x, int y, int z) {
                return y > world.getMinHeight() && y < world.getMaxHeight() && world.isChunkLoaded(x >> 4, z >> 4)
                        && world.getBlockAt(x, y, z).getType().isAir();
            }
            public boolean safeGap(int x, int y, int z) {
                if (y <= world.getMinHeight() || y + 2 >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) return false;
                return world.getBlockAt(x, y - 1, z).getType().isAir()
                        && world.getBlockAt(x, y, z).isPassable() && world.getBlockAt(x, y + 1, z).isPassable()
                        && world.getBlockAt(x, y + 2, z).isPassable();
            }
            public boolean water(int x, int y, int z) {
                if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) return false;
                Material type = world.getBlockAt(x, y, z).getType();
                return type == Material.WATER || type == Material.BUBBLE_COLUMN;
            }
            public boolean climbable(int x, int y, int z) {
                return y >= world.getMinHeight() && y < world.getMaxHeight() && world.isChunkLoaded(x >> 4, z >> 4)
                        && org.bukkit.Tag.CLIMBABLE.isTagged(world.getBlockAt(x, y, z).getType());
            }
            public double walkCost(int x, int y, int z) {
                if (world.getBlockAt(x, y, z).getType() == Material.WATER) return ActionCosts.WALK_ONE_IN_WATER_COST;
                if (world.getBlockAt(x, y - 1, z).getType() == Material.SOUL_SAND) return ActionCosts.WALK_ONE_OVER_SOUL_SAND_COST;
                return ActionCosts.WALK_ONE_BLOCK_COST;
            }
            public boolean passable(int x, int y, int z) {
                return y >= world.getMinHeight() && y < world.getMaxHeight()
                        && world.isChunkLoaded(x >> 4, z >> 4) && isPassableOrDoor(world.getBlockAt(x, y, z));
            }
        };
    }

    public Vector direction(Location at, Location target, long tick) {
        updateWorld(at.getWorld());
        Cell start = Cell.at(at), goal = Cell.at(target);
        Terrain source = terrain == null ? worldTerrain(at.getWorld()) : terrain;
        if (tick >= nextRepath && (destination == null || destination.distanceSquared(goal) > 4
                || search == null && path.isEmpty())) {
            destination = goal;
            rejectedActions.entrySet().removeIf(entry -> entry.getValue() <= tick);
            search = new Search(source, start, goal, goalToleranceSquared, allowParkour, allowWorldActions, rejectedActions.keySet());
            path.clear(); pathActions.clear();
            // A route may start in the destination block but still need to walk to its center.
            if (goalToleranceSquared == 0 && start.equals(goal) && source.canStand(goal.x, goal.y, goal.z)) {
                path.add(goal);
                search = null;
            }
            nextRepath = tick + 10;
        }
        if (search != null) {
            if (search.tick(BUDGET_PER_TICK)) {
                path.addAll(search.result());
                pathActions.putAll(search.resultActions());
                search = null;
            }
        }
        while (!path.isEmpty()) {
            Cell waypoint = path.peek();
            Action action = pathActions.getOrDefault(waypoint, Action.WALK);
            if (action == Action.MINE || action == Action.BRIDGE || action == Action.PILLAR) return new Vector();
            if (!source.canStand(waypoint.x, waypoint.y, waypoint.z)) {
                stop();
                return new Vector();
            }
            double dx = waypoint.x + 0.5 - at.getX(), dz = waypoint.z + 0.5 - at.getZ();
            boolean stillRisingInWater = source.water(start.x, start.y, start.z) && waypoint.y > at.getY() + .05;
            if (!stillRisingInWater && hasReached(at, waypoint.x + 0.5, waypoint.y, waypoint.z + 0.5)) {
                path.remove(); pathActions.remove(waypoint);
                continue;
            }
            Vector direction = new Vector(dx, 0, dz);
            return direction.lengthSquared() < 0.001 ? new Vector() : direction.normalize();
        }
        return new Vector();
    }

    /** Follow a route produced by a completed exact or multi-goal search. */
    public void followRoute(List<Cell> route, Cell goal, long tick) {
        followRoute(route, goal, tick, Map.of());
    }
    public void followRoute(List<Cell> route, Cell goal, long tick, Map<Cell, Action> actions) {
        path.clear(); pathActions.clear();
        path.addAll(route); pathActions.putAll(actions);
        destination = goal;
        search = null;
        nextRepath = tick + 10;
    }

    public Action pendingAction() { return path.isEmpty() ? Action.WALK : pathActions.getOrDefault(path.peek(), Action.WALK); }
    public Cell pendingTarget() { return path.peek(); }
    public void actionComplete() { if (!path.isEmpty()) pathActions.remove(path.peek()); }
    public void rejectAction(Cell position, long untilTick) { rejectAction(position, pendingAction(), untilTick); }
    public void rejectAction(Cell position, Action action, long untilTick) { rejectedActions.put(new ActionKey(position, action), untilTick); stop(); }

    /** True while a bounded search is still running. */
    public boolean isSearching() { return search != null; }

    public boolean shouldJump(Location at) {
        if (path.isEmpty()) return false;
        Cell next = path.peek();
        return next.y > at.getY() + 0.4 || allowParkour && next.y == at.getBlockY()
                && (Math.abs(next.x - at.getBlockX()) > 1 || Math.abs(next.z - at.getBlockZ()) > 1);
    }

    private void updateWorld(World world) {
        if (world == null) return;
        java.util.UUID id = world.getUID();
        if (currentWorld != null && !currentWorld.equals(id)) { rejectedActions.clear(); stop(); }
        currentWorld = id;
    }

    public void stop() {
        search = null;
        path.clear(); pathActions.clear();
        destination = null;
    }

    public static boolean canStand(Location at) {
        return standable(at.getWorld(), Cell.at(at));
    }

    public static boolean canTraverse(World world, Cell from, Cell to) {
        return standable(world, to) && hasClearance(worldTerrain(world), from, to);
    }

    public static RouteSearch planRoute(World world, Cell start, Cell destination) {
        Terrain source = worldTerrain(world);
        Map<Cell, Boolean> stands = new HashMap<>();
        Terrain cached = new Terrain() {
            public boolean canStand(int x, int y, int z) {
                return stands.computeIfAbsent(new Cell(x, y, z), cell -> standable(world, cell));
            }
            public boolean passable(int x, int y, int z) { return source.passable(x, y, z); }
            public double walkCost(int x, int y, int z) { return source.walkCost(x, y, z); }
            public boolean climbable(int x, int y, int z) { return source.climbable(x, y, z); }
        };
        return new RouteSearch(cached, start, destination);
    }

    /** Search a set of exact stand cells, accepting only a fully reached goal. */
    public static RouteSearch planRouteToAny(World world, Cell start, Set<Cell> destinations) {
        return planRouteToAny(world, start, destinations, false);
    }
    public static RouteSearch planRouteToAny(World world, Cell start, Set<Cell> destinations, boolean allowParkour) {
        if (destinations.isEmpty()) throw new IllegalArgumentException("At least one destination is required");
        return new RouteSearch(worldTerrain(world), start, destinations, allowParkour);
    }

    public RouteSearch planToAny(World world, Cell start, Set<Cell> destinations, long tick) {
        updateWorld(world);
        if (destinations.isEmpty()) throw new IllegalArgumentException("At least one destination is required");
        rejectedActions.entrySet().removeIf(entry -> entry.getValue() <= tick);
        return new RouteSearch(worldTerrain(world), start, destinations, allowParkour, allowWorldActions, rejectedActions.keySet());
    }

    public static final class RouteSearch {
        private final Search search;

        RouteSearch(Terrain terrain, Cell start, Cell destination) {
            search = new Search(terrain, start, destination, 0, false, false, Set.of());
        }

        RouteSearch(Terrain terrain, Cell start, Set<Cell> destinations) {
            this(terrain, start, destinations, false);
        }
        RouteSearch(Terrain terrain, Cell start, Set<Cell> destinations, boolean allowParkour) {
            this(terrain, start, destinations, allowParkour, false, Set.of());
        }
        RouteSearch(Terrain terrain, Cell start, Set<Cell> destinations, boolean allowParkour, boolean allowWorldActions, Set<ActionKey> rejected) {
            search = new Search(terrain, start, destinations, allowParkour, allowWorldActions, rejected);
        }

        /** True only if the search actually reached one of its destinations. */
        public boolean reached() { return search.reached; }
        public Cell reachedGoal() { return search.reached ? search.best.cell : null; }
        public Map<Cell, Action> actions() { return Map.copyOf(search.resultActions()); }

        /** Null while work remains, or the best reachable path once the search is done. */
        public List<Cell> advance(int budget) {
            return search.tick(budget) ? List.copyOf(search.result()) : null;
        }
    }

    public static boolean hasReached(Location at, Location waypoint) {
        return hasReached(at, waypoint.getX(), waypoint.getY(), waypoint.getZ());
    }

    private static boolean hasReached(Location at, double x, double y, double z) {
        double dx = x - at.getX(), dz = z - at.getZ();
        return dx * dx + dz * dz < 0.2 && Math.abs(y - at.getY()) < 0.6;
    }

    private static boolean standable(World world, Cell cell) {
        if (cell.y <= world.getMinHeight() || cell.y + 1 >= world.getMaxHeight()
                || !world.isChunkLoaded(cell.x >> 4, cell.z >> 4)) return false;
        Block feet = world.getBlockAt(cell.x, cell.y, cell.z);
        Block head = feet.getRelative(0, 1, 0), floor = feet.getRelative(0, -1, 0);
        if (hazard(feet.getType()) || hazard(head.getType()) || hazard(floor.getType())) return false;
        boolean swimSurface = (feet.getType() == Material.WATER || feet.getType() == Material.BUBBLE_COLUMN) && isPassableOrDoor(head);
        boolean ladder = org.bukkit.Tag.CLIMBABLE.isTagged(feet.getType()) && isPassableOrDoor(head);
        if (swimSurface || ladder) return true;
        boolean solidFloor = floor.getType().isSolid() && !floor.getCollisionShape().getBoundingBoxes().isEmpty();
        boolean lowFoothold = isLowWalkableBlock(feet) && isPassableOrDoor(head.getRelative(0, 1, 0));
        return (isPassableOrDoor(feet) || lowFoothold) && isPassableOrDoor(head) && (solidFloor || lowFoothold);
    }

    /** Returns true when a block is passable, a hand-openable door/fence gate, or a walkable bottom slab. */
    static boolean isPassableOrDoor(Block block) {
        if (block.isPassable() || org.bukkit.Tag.CLIMBABLE.isTagged(block.getType())) return true;
        if (isOpenableDoorOrGate(block)) return true;
        return isLowWalkableBlock(block);
    }

    public static boolean isOpenableDoorOrGate(Block block) {
        Material type = block.getType();
        if (type == Material.IRON_DOOR || type == Material.IRON_TRAPDOOR) return false;
        var data = block.getBlockData();
        return data instanceof org.bukkit.block.data.type.Door || data instanceof org.bukkit.block.data.type.Gate;
    }

    private static boolean isLowWalkableBlock(Block block) {
        var data = block.getBlockData();
        if (data instanceof org.bukkit.block.data.type.Slab slab
                && slab.getType() == org.bukkit.block.data.type.Slab.Type.BOTTOM) {
            return true;
        }
        return org.bukkit.Tag.WOOL_CARPETS.isTagged(block.getType());
    }

    private static boolean hazard(Material type) {
        return switch (type) {
            case LAVA, FIRE, SOUL_FIRE, CACTUS, MAGMA_BLOCK, SWEET_BERRY_BUSH,
                    POWDER_SNOW, CAMPFIRE, SOUL_CAMPFIRE, WITHER_ROSE -> true;
            default -> false;
        };
    }

    public record Cell(int x, int y, int z) {
        public static Cell at(Location at) { return new Cell(at.getBlockX(), at.getBlockY(), at.getBlockZ()); }
        int distanceSquared(Cell other) {
            int dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }
        double heuristic(Cell goal) { return Math.hypot(x - goal.x, z - goal.z) + Math.abs(y - goal.y); }
    }

    private static boolean hasClearance(Terrain terrain, Cell from, Cell to) {
        if (from.x != to.x && from.z != to.z) {
            // Do not let the player's bounding box cut through either corner.
            if (from.y != to.y || !terrain.passable(to.x, from.y, from.z)
                    || !terrain.passable(to.x, from.y + 1, from.z)
                    || !terrain.passable(from.x, from.y, to.z)
                    || !terrain.passable(from.x, from.y + 1, to.z)) return false;
        }
        if (to.y > from.y && !terrain.passable(from.x, from.y + 2, from.z)) return false;
        for (int y = to.y + 2; y <= from.y + 1; y++) {
            if (!terrain.passable(to.x, y, to.z)) return false;
        }
        return true;
    }

    private static final class Search {
        final Terrain terrain;
        final Cell start, goal;
        final Set<Cell> goals;
        final int goalToleranceSquared;
        final boolean allowParkour;
        final boolean allowWorldActions;
        final Set<ActionKey> rejectedActions;
        final BinaryHeapOpenSet open = new BinaryHeapOpenSet();
        final Map<Cell, PathNode> nodes = new HashMap<>();
        final Map<Cell, Double> estimates = new HashMap<>();
        PathNode best;
        int expanded;
        boolean reached;

        Search(Terrain terrain, Cell start, Cell goal, int goalToleranceSquared, boolean allowParkour, boolean allowWorldActions, Set<ActionKey> rejectedActions) {
            this.terrain = terrain;
            this.start = start;
            this.goal = goal;
            this.goals = Set.of(goal);
            this.goalToleranceSquared = goalToleranceSquared;
            this.allowParkour = allowParkour; this.allowWorldActions = allowWorldActions; this.rejectedActions = Set.copyOf(rejectedActions);
            initialize();
        }

        Search(Terrain terrain, Cell start, Set<Cell> goals, boolean allowParkour, boolean allowWorldActions, Set<ActionKey> rejectedActions) {
            this.terrain = terrain;
            this.start = start;
            this.goals = Set.copyOf(goals);
            this.goal = this.goals.iterator().next();
            this.goalToleranceSquared = 0;
            this.allowParkour = allowParkour; this.allowWorldActions = allowWorldActions; this.rejectedActions = Set.copyOf(rejectedActions);
            initialize();
        }

        private void initialize() {
            PathNode first = node(start);
            first.cost = 0;
            first.combinedCost = first.estimatedCostToGoal;
            best = first;
            open.insert(first);
        }
        private PathNode node(Cell cell) { return nodes.computeIfAbsent(cell, c -> new PathNode(c, heuristic(c))); }
        private double heuristic(Cell cell) {
            return estimates.computeIfAbsent(cell, position -> {
                double bestDistance = Double.POSITIVE_INFINITY;
                for (Cell candidate : goals) bestDistance = Math.min(bestDistance,
                        Math.hypot(position.x - candidate.x, position.z - candidate.z) * ActionCosts.WALK_ONE_BLOCK_COST);
                return bestDistance;
            });
        }
        private double remainingDistance(Cell cell) {
            double distance = Double.POSITIVE_INFINITY;
            for (Cell candidate : goals) distance = Math.min(distance, cell.heuristic(candidate));
            return distance;
        }
        private boolean isGoal(Cell cell) {
            return goals.size() == 1 ? cell.distanceSquared(goal) <= goalToleranceSquared : goals.contains(cell);
        }

        private void relax(PathNode current, Cell next, double actionCost, Action action) {
            PathNode neighbor = node(next);
            double cost = current.cost + actionCost;
            if (cost < neighbor.cost) {
                neighbor.previous = current; neighbor.cost = cost; neighbor.action = action;
                neighbor.combinedCost = cost + neighbor.estimatedCostToGoal;
                if (neighbor.isOpen()) open.update(neighbor); else open.insert(neighbor);
            }
        }
        boolean tick(int budget) {
            for (int step = 0; step < budget; step++) {
                if (open.isEmpty() || expanded >= MAX_VISITED) return true;
                PathNode current = open.removeLowest();
                expanded++;
                Cell cell = current.cell;
                if (remainingDistance(cell) < remainingDistance(best.cell)) best = current;
                if (isGoal(cell)) { best = current; reached = true; return true; }
                if (allowWorldActions) {
                    Cell up = new Cell(cell.x, cell.y + 1, cell.z);
                    if (!rejectedActions.contains(new ActionKey(up, Action.PILLAR)) && terrain.placeable(cell.x, cell.y, cell.z)
                            && terrain.passable(cell.x, cell.y + 1, cell.z) && terrain.passable(cell.x, cell.y + 2, cell.z))
                        relax(current, up, ActionCosts.JUMP_ONE_BLOCK_COST + 20, Action.PILLAR);
                    for (int[] offset : DIRECTIONS) {
                        if (offset[0] != 0 && offset[1] != 0) continue;
                        Cell next = new Cell(cell.x + offset[0], cell.y, cell.z + offset[1]);
                        if (Math.abs(next.x - start.x) > RANGE || Math.abs(next.z - start.z) > RANGE) continue;
                        boolean feet = terrain.passable(next.x, next.y, next.z);
                        boolean head = terrain.passable(next.x, next.y + 1, next.z);
                        if (!rejectedActions.contains(new ActionKey(next, Action.MINE)) && (!feet || !head) && terrain.supported(next.x, next.y, next.z) && (feet || terrain.diggable(next.x, next.y, next.z))
                                && (head || terrain.diggable(next.x, next.y + 1, next.z))
                                && terrain.safeOverhead(next.x, next.y + 2, next.z))
                            relax(current, next, ActionCosts.WALK_ONE_BLOCK_COST + (feet ? 0 : 30) + (head ? 0 : 30), Action.MINE);
                        else if (!rejectedActions.contains(new ActionKey(next, Action.BRIDGE)) && feet && head && terrain.placeable(next.x, next.y - 1, next.z)
                                && !terrain.canStand(next.x, next.y, next.z))
                            relax(current, next, ActionCosts.WALK_ONE_BLOCK_COST + 20, Action.BRIDGE);
                    }
                }
                if (terrain.water(cell.x, cell.y, cell.z)) {
                    for (int dy : new int[]{1, -1}) {
                        Cell next = new Cell(cell.x, cell.y + dy, cell.z);
                        if (terrain.water(next.x, next.y, next.z) && terrain.canStand(next.x, next.y, next.z)) {
                            relax(current, next, ActionCosts.WALK_ONE_IN_WATER_COST, Action.SWIM);
                        }
                    }
                }
                if (terrain.climbable(cell.x, cell.y, cell.z)) {
                    for (int dy : new int[]{1, -1}) {
                        Cell next = new Cell(cell.x, cell.y + dy, cell.z);
                        if (!terrain.climbable(next.x, next.y, next.z) || !terrain.canStand(next.x, next.y, next.z)
                                || !terrain.passable(next.x, next.y + 1, next.z)) continue;
                        double cost = current.cost + (dy > 0 ? ActionCosts.LADDER_UP_ONE_COST : ActionCosts.LADDER_DOWN_ONE_COST);
                        PathNode neighbor = node(next);
                        if (cost < neighbor.cost) {
                            neighbor.previous = current; neighbor.cost = cost; neighbor.action = Action.CLIMB;
                            neighbor.combinedCost = cost + neighbor.estimatedCostToGoal;
                            if (neighbor.isOpen()) open.update(neighbor); else open.insert(neighbor);
                        }
                    }
                }
                if (allowParkour && terrain.canStand(cell.x, cell.y, cell.z) && terrain.passable(cell.x, cell.y + 2, cell.z)) {
                    for (int[] offset : DIRECTIONS) {
                        if (offset[0] != 0 && offset[1] != 0) continue;
                        for (int distance = 2; distance <= 4; distance++) {
                            int midX = cell.x + offset[0] * (distance - 1), midZ = cell.z + offset[1] * (distance - 1);
                            if (!terrain.safeGap(midX, cell.y, midZ)) break;
                            int landingX = cell.x + offset[0] * distance, landingZ = cell.z + offset[1] * distance;
                            if (Math.abs(landingX - start.x) > RANGE || Math.abs(landingZ - start.z) > RANGE) break;
                            boolean found = false;
                            for (int dy : new int[]{0, 1, -1}) {
                                Cell landing = new Cell(landingX, cell.y + dy, landingZ);
                                if (!terrain.canStand(landing.x, landing.y, landing.z) || rejectedActions.contains(new ActionKey(landing, Action.PARKOUR))) continue;
                                if (dy > 0 && !terrain.passable(landing.x, landing.y + 1, landing.z)) continue;
                                double vertical = dy > 0 ? ActionCosts.JUMP_ONE_BLOCK_COST : dy < 0 ? ActionCosts.FALL_N_BLOCKS_COST[1] : 0;
                                relax(current, landing, distance * ActionCosts.SPRINT_ONE_BLOCK_COST + ActionCosts.JUMP_ONE_BLOCK_COST + vertical, Action.PARKOUR);
                                found = true;
                            }
                            if (found) break;
                        }
                    }
                }
                for (int[] offset : DIRECTIONS) {
                    for (int dy : VERTICAL_STEPS) {
                        Cell next = new Cell(cell.x + offset[0], cell.y + dy, cell.z + offset[1]);
                        if (Math.abs(next.x - start.x) > RANGE || Math.abs(next.z - start.z) > RANGE
                                || !terrain.canStand(next.x, next.y, next.z)) continue;
                        if (!hasClearance(terrain, cell, next)) continue;
                        // Baritone's action costs estimate time rather than treating all terrain alike.
                        double actionCost = terrain.walkCost(next.x, next.y, next.z)
                                * (offset[0] != 0 && offset[1] != 0 ? Math.sqrt(2) : 1);
                        if (dy > 0) actionCost += ActionCosts.JUMP_ONE_BLOCK_COST;
                        else if (dy < 0) actionCost += ActionCosts.FALL_N_BLOCKS_COST[-dy];
                        double cost = current.cost + actionCost;
                        PathNode neighbor = node(next);
                        if (cost < neighbor.cost) {
                            neighbor.previous = current;
                            neighbor.action = Action.WALK;
                            neighbor.cost = cost;
                            neighbor.combinedCost = cost + neighbor.estimatedCostToGoal;
                            if (neighbor.isOpen()) open.update(neighbor);
                            else open.insert(neighbor);
                        }
                        break;
                    }
                }
            }
            return false;
        }

        Map<Cell, Action> resultActions() {
            Map<Cell, Action> actions = new HashMap<>();
            for (PathNode current = best; current != null && !current.cell.equals(start); current = current.previous)
                if (current.action != Action.WALK) actions.put(current.cell, current.action);
            return actions;
        }
        ArrayDeque<Cell> result() {
            ArrayDeque<Cell> result = new ArrayDeque<>();
            for (PathNode current = best; current != null && !current.cell.equals(start); current = current.previous) {
                result.addFirst(current.cell);
            }
            return result;
        }
    }
}
