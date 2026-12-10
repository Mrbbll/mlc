// Standalone adaptation of Citizens2 AStarNavigationStrategy's incremental planner and waypoint follower.
// Licensed under OSL-3.0; see META-INF/mlc-bot/CITIZENS-LICENSE.txt.
package com.mlc.mlcbot.navigation;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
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
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] VERTICAL_STEPS = {0, 1, -1, -2, -3};
    private final ArrayDeque<Cell> path = new ArrayDeque<>();
    private Search search;
    private Cell destination;
    private long nextRepath;
    private final Terrain terrain;
    private final int goalToleranceSquared;

    public BotNavigator() { this(null, false); }

    public BotNavigator(boolean exactDestination) { this(null, exactDestination); }

    BotNavigator(Terrain terrain) { this(terrain, false); }

    BotNavigator(Terrain terrain, boolean exactDestination) {
        this.terrain = terrain;
        goalToleranceSquared = exactDestination ? 0 : 1;
    }

    interface Terrain {
        boolean canStand(int x, int y, int z);
        boolean passable(int x, int y, int z);
    }

    private static Terrain worldTerrain(World world) {
        return new Terrain() {
            public boolean canStand(int x, int y, int z) { return standable(world, new Cell(x, y, z)); }
            public boolean passable(int x, int y, int z) {
                return y >= world.getMinHeight() && y < world.getMaxHeight()
                        && world.isChunkLoaded(x >> 4, z >> 4) && isPassableOrDoor(world.getBlockAt(x, y, z));
            }
        };
    }

    public Vector direction(Location at, Location target, long tick) {
        Cell start = Cell.at(at), goal = Cell.at(target);
        Terrain source = terrain == null ? worldTerrain(at.getWorld()) : terrain;
        if (tick >= nextRepath && (destination == null || destination.distanceSquared(goal) > 4
                || search == null && path.isEmpty())) {
            destination = goal;
            search = new Search(source, start, goal, goalToleranceSquared);
            path.clear();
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
                search = null;
            }
        }
        while (!path.isEmpty()) {
            Cell waypoint = path.peek();
            if (!source.canStand(waypoint.x, waypoint.y, waypoint.z)) {
                stop();
                return new Vector();
            }
            double dx = waypoint.x + 0.5 - at.getX(), dz = waypoint.z + 0.5 - at.getZ();
            if (hasReached(at, waypoint.x + 0.5, waypoint.y, waypoint.z + 0.5)) {
                path.remove();
                continue;
            }
            Vector direction = new Vector(dx, 0, dz);
            return direction.lengthSquared() < 0.001 ? new Vector() : direction.normalize();
        }
        return new Vector();
    }

    public boolean shouldJump(Location at) {
        return !path.isEmpty() && path.peek().y > at.getY() + 0.4;
    }

    public void stop() {
        search = null;
        path.clear();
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
        };
        return new RouteSearch(cached, start, destination);
    }

    public static final class RouteSearch {
        private final Search search;

        RouteSearch(Terrain terrain, Cell start, Cell destination) {
            search = new Search(terrain, start, destination, 0);
        }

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
        boolean swimSurface = feet.getType() == Material.WATER && isPassableOrDoor(head);
        if (swimSurface) return true;
        boolean solidFloor = floor.getType().isSolid() && !floor.getCollisionShape().getBoundingBoxes().isEmpty();
        boolean lowFoothold = isLowWalkableBlock(feet) && isPassableOrDoor(head.getRelative(0, 1, 0));
        return (isPassableOrDoor(feet) || lowFoothold) && isPassableOrDoor(head) && (solidFloor || lowFoothold);
    }

    /** Returns true when a block is passable, a hand-openable door/fence gate, or a walkable bottom slab. */
    static boolean isPassableOrDoor(Block block) {
        if (block.isPassable()) return true;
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

    private record Entry(Cell cell, double cost, double estimate) { }

    private static boolean hasClearance(Terrain terrain, Cell from, Cell to) {
        if (to.y > from.y && !terrain.passable(from.x, from.y + 2, from.z)) return false;
        for (int y = to.y + 2; y <= from.y + 1; y++) {
            if (!terrain.passable(to.x, y, to.z)) return false;
        }
        return true;
    }

    private static final class Search {
        final Terrain terrain;
        final Cell start, goal;
        final int goalToleranceSquared;
        final PriorityQueue<Entry> open = new PriorityQueue<>(Comparator.comparingDouble(Entry::estimate));
        final Map<Cell, Double> costs = new HashMap<>();
        final Map<Cell, Cell> parents = new HashMap<>();
        final Set<Cell> closed = new HashSet<>();
        Cell best;

        Search(Terrain terrain, Cell start, Cell goal, int goalToleranceSquared) {
            this.terrain = terrain;
            this.start = start;
            this.goal = goal;
            this.goalToleranceSquared = goalToleranceSquared;
            best = start;
            costs.put(start, 0.0);
            open.add(new Entry(start, 0, start.heuristic(goal)));
        }

        boolean tick(int budget) {
            for (int step = 0; step < budget; step++) {
                if (open.isEmpty() || closed.size() >= MAX_VISITED) return true;
                Entry current = open.remove();
                Cell cell = current.cell;
                if (!closed.add(cell)) continue;
                if (cell.heuristic(goal) < best.heuristic(goal)) best = cell;
                if (cell.distanceSquared(goal) <= goalToleranceSquared) { best = cell; return true; }
                for (int[] offset : DIRECTIONS) {
                    for (int dy : VERTICAL_STEPS) {
                        Cell next = new Cell(cell.x + offset[0], cell.y + dy, cell.z + offset[1]);
                        if (Math.abs(next.x - start.x) > RANGE || Math.abs(next.z - start.z) > RANGE
                                || !terrain.canStand(next.x, next.y, next.z)) continue;
                        if (!hasClearance(terrain, cell, next)) continue;
                        double cost = current.cost + 1 + Math.abs(dy) * 0.5;
                        if (cost < costs.getOrDefault(next, Double.POSITIVE_INFINITY)) {
                            costs.put(next, cost);
                            parents.put(next, cell);
                            open.add(new Entry(next, cost, cost + next.heuristic(goal)));
                        }
                        break;
                    }
                }
            }
            return false;
        }

        ArrayDeque<Cell> result() {
            ArrayDeque<Cell> result = new ArrayDeque<>();
            for (Cell cell = best; cell != null && !cell.equals(start); cell = parents.get(cell)) {
                result.addFirst(cell);
            }
            return result;
        }
    }
}
