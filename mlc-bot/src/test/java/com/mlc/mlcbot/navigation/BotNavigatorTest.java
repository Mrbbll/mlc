package com.mlc.mlcbot.navigation;

import java.util.HashSet;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BotNavigatorTest {
    private static final class Grid implements BotNavigator.Terrain {
        final Set<String> blocked = new HashSet<>();
        final Set<String> slow = new HashSet<>();
        public double walkCost(int x, int y, int z) {
            return slow.contains(x + ":" + z) ? 100 : com.mlc.mlcbot.navigation.baritone.ActionCosts.WALK_ONE_BLOCK_COST;
        }
        int examined;
        public boolean canStand(int x, int y, int z) {
            examined++;
            return y == 64 && !blocked.contains(x + ":" + z);
        }
        public boolean passable(int x, int y, int z) {
            return !blocked.contains(x + ":" + z);
        }
    }

    @Test void routesAroundWallInsteadOfCrossingIt() {
        Grid grid = new Grid();
        for (int z = -2; z <= 2; z++) grid.blocked.add("3:" + z);
        BotNavigator nav = new BotNavigator(grid);
        Location at = new Location(null, 0.5, 64, 0.5);
        Location target = new Location(null, 7.5, 64, 0.5);
        boolean detoured = false;
        for (int tick = 0; tick < 200; tick++) {
            Vector move = nav.direction(at, target, tick).multiply(0.2);
            at.add(move);
            assertFalse(grid.blocked.contains(at.getBlockX() + ":" + at.getBlockZ()), "walked through wall");
            detoured |= Math.abs(at.getZ() - 0.5) > 2.5;
            if (at.toVector().distance(target.toVector()) < 1.5) break;
        }
        assertTrue(detoured);
        assertTrue(at.toVector().distance(target.toVector()) < 1.5, "failed to reach opponent around wall");
    }

    @Test void abandonsPathWhenTerrainChanges() {
        Grid grid = new Grid();
        BotNavigator nav = new BotNavigator(grid);
        Location at = new Location(null, 0.5, 64, 0.5), target = new Location(null, 5.5, 64, 0.5);
        assertTrue(nav.direction(at, target, 0).lengthSquared() > 0);
        grid.blocked.add("1:0");
        assertEquals(0, nav.direction(at, target, 1).lengthSquared());
        for (int tick = 2; tick < 12; tick++) nav.direction(at, target, tick);
        assertTrue(nav.direction(at, target, 12).lengthSquared() > 0, "did not plan a replacement route");
    }

    @Test void routeEntersTheWaypointBlockWhileCombatCanStopOneBlockAway() {
        Grid grid = new Grid();
        Location at = new Location(null, 0.5, 64, 0.5);
        Location waypoint = new Location(null, 1.5, 64, 0.5);

        assertEquals(0, new BotNavigator(grid).direction(at, waypoint, 0).lengthSquared());
        BotNavigator route = new BotNavigator(grid, true);
        for (int tick = 0; tick < 20 && !BotNavigator.hasReached(at, waypoint); tick++) {
            at.add(route.direction(at, waypoint, tick).multiply(0.2));
        }
        assertTrue(BotNavigator.hasReached(at, waypoint));
        assertEquals(waypoint.getBlockX(), at.getBlockX());
    }

    @Test void routeMovesToTheCenterWhenStartingInsideTheWaypointBlock() {
        Location at = new Location(null, 0.01, 64, 0.01);
        Location waypoint = new Location(null, 0.5, 64, 0.5);
        assertFalse(BotNavigator.hasReached(at, waypoint));
        assertTrue(new BotNavigator(new Grid(), true).direction(at, waypoint, 0).getX() > 0);
    }

    @Test void boundsWorkForUnreachableTargetAndNeverLeavesSearchRange() {
        Grid grid = new Grid();
        BotNavigator nav = new BotNavigator(grid);
        Location at = new Location(null, 0.5, 64, 0.5), target = new Location(null, 1000.5, 64, 0.5);
        for (int tick = 0; tick < 25; tick++) {
            int before = grid.examined;
            Vector move = nav.direction(at, target, tick);
            assertTrue(grid.examined - before <= 96 * 40 + 1, "search exceeded tick budget");
            assertTrue(Double.isFinite(move.lengthSquared()));
        }
        assertTrue(grid.examined <= 2048 * 40 + 25, "search exceeded total node limit");
    }

    @Test void packetRouteCanBePlannedInSharedBudgetSlices() {
        Grid grid = new Grid();
        grid.blocked.add("2:0");
        var goal = new BotNavigator.Cell(5, 64, 0);
        var search = new BotNavigator.RouteSearch(grid, new BotNavigator.Cell(0, 64, 0), goal);
        assertNull(search.advance(1));
        var path = search.advance(96);
        assertNotNull(path);
        assertEquals(goal, path.getLast());
        assertFalse(path.contains(new BotNavigator.Cell(2, 64, 0)));
    }

    @Test void multiGoalChoosesReachableStandWhenNearestIsEnclosed() {
        Grid grid = new Grid();
        BotNavigator.Cell trapped = new BotNavigator.Cell(3, 64, 0);
        BotNavigator.Cell reachable = new BotNavigator.Cell(3, 64, 4);
        grid.blocked.addAll(Set.of("2:0", "4:0", "3:-1", "3:1"));
        var search = new BotNavigator.RouteSearch(grid, new BotNavigator.Cell(0, 64, 0), Set.of(trapped, reachable));
        java.util.List<BotNavigator.Cell> path = null;
        for (int i = 0; i < 100 && path == null; i++) path = search.advance(16);
        assertNotNull(path);
        assertTrue(search.reached());
        assertEquals(reachable, search.reachedGoal());
        assertEquals(reachable, path.getLast());
    }

    @Test void multiGoalReportsUnreachableRatherThanTreatingPartialRouteAsSuccess() {
        Grid grid = new Grid();
        grid.blocked.addAll(Set.of("2:0", "4:0", "3:-1", "3:1"));
        var search = new BotNavigator.RouteSearch(grid, new BotNavigator.Cell(0, 64, 0), Set.of(new BotNavigator.Cell(3, 64, 0)));
        java.util.List<BotNavigator.Cell> path = null;
        for (int i = 0; i < 300 && path == null; i++) path = search.advance(16);
        assertNotNull(path);
        assertFalse(search.reached());
        assertNull(search.reachedGoal());
    }

    @Test void plannedRouteIsFollowedWithoutReplacingItsDestination() {
        Grid grid = new Grid();
        BotNavigator nav = new BotNavigator(grid, true);
        var first = new BotNavigator.Cell(1, 64, 0);
        var goal = new BotNavigator.Cell(2, 64, 0);
        nav.followRoute(java.util.List.of(first, goal), goal, 0);
        Location at = new Location(null, .5, 64, .5);
        Location target = new Location(null, 2.5, 64, .5);
        for (int tick = 0; tick < 40 && !BotNavigator.hasReached(at, target); tick++)
            at.add(nav.direction(at, target, tick).multiply(.2));
        assertTrue(BotNavigator.hasReached(at, target));
    }

    @Test void diagonalRouteDoesNotCutThroughBlockedCorners() {
        Grid grid = new Grid();
        grid.blocked.add("1:0");
        grid.blocked.add("0:1");
        var start = new BotNavigator.Cell(0, 64, 0);
        var goal = new BotNavigator.Cell(1, 64, 1);
        var search = new BotNavigator.RouteSearch(grid, start, Set.of(goal));
        java.util.List<BotNavigator.Cell> path = null;
        for (int i = 0; i < 100 && path == null; i++) path = search.advance(96);
        assertNotNull(path);
        assertTrue(search.reached());
        assertTrue(path.size() > 1, "diagonal clipped between blocked corners");
    }

    @Test void choosesLongerFastRouteOverCostlyTerrain() {
        Grid grid = new Grid();
        grid.slow.addAll(Set.of("1:0", "2:0", "3:0"));
        var goal = new BotNavigator.Cell(4, 64, 0);
        var search = new BotNavigator.RouteSearch(grid, new BotNavigator.Cell(0, 64, 0), Set.of(goal));
        java.util.List<BotNavigator.Cell> path = null;
        for (int i = 0; i < 100 && path == null; i++) path = search.advance(96);
        assertTrue(search.reached());
        assertNotNull(path);
        assertTrue(path.stream().noneMatch(cell -> grid.slow.contains(cell.x() + ":" + cell.z())));
    }

    @Test void searchesVerticalLadderWithoutInventingUnsupportedVerticalMoves() {
        BotNavigator.Terrain ladder = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return x == 0 && z == 0 && y >= 64 && y <= 67; }
            public boolean passable(int x, int y, int z) { return x == 0 && z == 0; }
            public boolean climbable(int x, int y, int z) { return x == 0 && z == 0 && y >= 64 && y <= 67; }
        };
        var goal = new BotNavigator.Cell(0, 67, 0);
        var search = new BotNavigator.RouteSearch(ladder, new BotNavigator.Cell(0, 64, 0), Set.of(goal));
        var path = search.advance(96);
        assertNotNull(path);
        assertTrue(search.reached());
        assertEquals(java.util.List.of(new BotNavigator.Cell(0, 65, 0), new BotNavigator.Cell(0, 66, 0), goal), path);
    }

    @Test void oneBlockGapRequiresExplicitParkourAndSafeLanding() {
        BotNavigator.Terrain gap = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return y == 64 && z == 0 && (x == 0 || x == 2); }
            public boolean passable(int x, int y, int z) { return y >= 64 && y <= 66 && z == 0 && x >= 0 && x <= 2; }
            public boolean safeGap(int x, int y, int z) { return x == 1 && y == 64 && z == 0; }
        };
        var start = new BotNavigator.Cell(0, 64, 0);
        var goal = new BotNavigator.Cell(2, 64, 0);
        var disabled = new BotNavigator.RouteSearch(gap, start, Set.of(goal), false);
        assertNotNull(disabled.advance(96));
        assertFalse(disabled.reached());
        var enabled = new BotNavigator.RouteSearch(gap, start, Set.of(goal), true);
        assertEquals(java.util.List.of(goal), enabled.advance(96));
        assertTrue(enabled.reached());
        var nav = new BotNavigator(gap, true, true);
        nav.followRoute(java.util.List.of(goal), goal, 0);
        assertTrue(nav.shouldJump(new Location(null, .5, 64, .5)));
    }

    @Test void searchPlansMiningOnlyWhenWorldActionsAreEnabled() {
        BotNavigator.Terrain corridor = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return y == 64 && z == 0 && (x == 0 || x == 2); }
            public boolean passable(int x, int y, int z) { return z == 0 && x >= 0 && x <= 2 && y >= 64 && y <= 65 && !(x == 1 && y == 64); }
            public boolean diggable(int x, int y, int z) { return x == 1 && y == 64 && z == 0; }
            public boolean supported(int x, int y, int z) { return y == 64 && z == 0 && x >= 0 && x <= 2; }
        };
        var start = new BotNavigator.Cell(0, 64, 0); var goal = new BotNavigator.Cell(2, 64, 0);
        var search = new BotNavigator.RouteSearch(corridor, start, Set.of(goal), false, true, Set.of());
        assertNotNull(search.advance(96)); assertTrue(search.reached());
        assertEquals(BotNavigator.Action.MINE, search.actions().get(new BotNavigator.Cell(1, 64, 0)));
        var denied = new BotNavigator.RouteSearch(corridor, start, Set.of(goal), false, true, Set.of(new BotNavigator.ActionKey(new BotNavigator.Cell(1, 64, 0), BotNavigator.Action.MINE)));
        assertNotNull(denied.advance(96)); assertFalse(denied.reached());
    }
    @Test void searchPlansBridgeAndPillarActions() {
        BotNavigator.Terrain terrain = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return y == 64 && z == 0 && (x == 0 || x == 2); }
            public boolean passable(int x, int y, int z) { return z == 0 && x >= 0 && x <= 2 && y >= 64 && y <= 67; }
            public boolean placeable(int x, int y, int z) { return z == 0 && (x == 1 && y == 63 || x == 0 && y == 64); }
        };
        var start = new BotNavigator.Cell(0, 64, 0); var goal = new BotNavigator.Cell(2, 64, 0);
        var bridge = new BotNavigator.RouteSearch(terrain, start, Set.of(goal), false, true, Set.of());
        assertNotNull(bridge.advance(96)); assertTrue(bridge.reached());
        assertEquals(BotNavigator.Action.BRIDGE, bridge.actions().get(new BotNavigator.Cell(1, 64, 0)));
        var up = new BotNavigator.Cell(0, 65, 0);
        var pillar = new BotNavigator.RouteSearch(terrain, start, Set.of(up), false, true, Set.of());
        assertNotNull(pillar.advance(96)); assertTrue(pillar.reached());
        assertEquals(BotNavigator.Action.PILLAR, pillar.actions().get(up));
    }

    @Test void plannedBlockActionWaitsForExecutorBeforeFollowingRoute() {
        Grid grid = new Grid();
        var nav = new BotNavigator(grid, true, true, true);
        var goal = new BotNavigator.Cell(1, 64, 0);
        nav.followRoute(java.util.List.of(goal), goal, 0, java.util.Map.of(goal, BotNavigator.Action.MINE));
        Location at = new Location(null, .5, 64, .5), target = new Location(null, 1.5, 64, .5);
        assertEquals(0, nav.direction(at, target, 0).lengthSquared());
        assertEquals(BotNavigator.Action.MINE, nav.pendingAction());
        nav.actionComplete();
        assertTrue(nav.direction(at, target, 1).lengthSquared() > 0);
    }
    @Test void parkourSearchCanCrossSeveralClearGaps() {
        BotNavigator.Terrain gap = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return y == 64 && z == 0 && (x == 0 || x == 4); }
            public boolean passable(int x, int y, int z) { return y >= 64 && y <= 66 && z == 0 && x >= 0 && x <= 4; }
            public boolean safeGap(int x, int y, int z) { return x > 0 && x < 4 && y == 64 && z == 0; }
        };
        var goal = new BotNavigator.Cell(4, 64, 0);
        var search = new BotNavigator.RouteSearch(gap, new BotNavigator.Cell(0, 64, 0), Set.of(goal), true);
        assertEquals(java.util.List.of(goal), search.advance(96));
        assertTrue(search.reached()); assertEquals(BotNavigator.Action.PARKOUR, search.actions().get(goal));
    }

    @Test void fallingOverheadBlocksPreventMiningRoute() {
        BotNavigator.Terrain terrain = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return y == 64 && z == 0 && (x == 0 || x == 2); }
            public boolean passable(int x, int y, int z) { return z == 0 && x >= 0 && x <= 2 && y == 65; }
            public boolean diggable(int x, int y, int z) { return x == 1 && y == 64 && z == 0; }
            public boolean supported(int x, int y, int z) { return y == 64 && z == 0; }
            public boolean safeOverhead(int x, int y, int z) { return false; }
        };
        var search = new BotNavigator.RouteSearch(terrain, new BotNavigator.Cell(0, 64, 0),
                Set.of(new BotNavigator.Cell(2, 64, 0)), false, true, Set.of());
        assertNotNull(search.advance(96)); assertFalse(search.reached());
    }

    @Test void parkourCanPlanLandingOneBlockHigherOrLower() {
        for (int elevation : new int[]{1, -1}) {
            BotNavigator.Terrain gap = new BotNavigator.Terrain() {
                public boolean canStand(int x, int y, int z) { return z == 0 && (x == 0 && y == 64 || x == 2 && y == 64 + elevation); }
                public boolean passable(int x, int y, int z) { return z == 0 && x >= 0 && x <= 2 && y >= 63 && y <= 67; }
                public boolean safeGap(int x, int y, int z) { return x == 1 && y == 64 && z == 0; }
            };
            var goal = new BotNavigator.Cell(2, 64 + elevation, 0);
            var search = new BotNavigator.RouteSearch(gap, new BotNavigator.Cell(0, 64, 0), Set.of(goal), true);
            assertNotNull(search.advance(96)); assertTrue(search.reached());
            assertEquals(BotNavigator.Action.PARKOUR, search.actions().get(goal));
        }
    }

    @Test void plansVerticalSwimmingWithoutInventingLandOrLadder() {
        BotNavigator.Terrain water = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return water(x, y, z); }
            public boolean passable(int x, int y, int z) { return water(x, y, z); }
            public boolean water(int x, int y, int z) { return x == 0 && z == 0 && y >= 60 && y <= 64; }
        };
        var goal = new BotNavigator.Cell(0, 64, 0);
        var search = new BotNavigator.RouteSearch(water, new BotNavigator.Cell(0, 60, 0), goal);
        java.util.List<BotNavigator.Cell> route = null;
        for (int i = 0; i < 20 && route == null; i++) route = search.advance(96);
        assertTrue(search.reached());
        assertEquals(goal, route.getLast());
        assertEquals(BotNavigator.Action.SWIM, search.actions().get(goal));
    }

    @Test void rejectingPillarDoesNotRejectSwimmingAtTheSameCell() {
        BotNavigator.Terrain terrain = new BotNavigator.Terrain() {
            public boolean canStand(int x, int y, int z) { return water(x,y,z); }
            public boolean passable(int x, int y, int z) { return water(x,y,z); }
            public boolean water(int x, int y, int z) { return x == 0 && z == 0 && y >= 64 && y <= 66; }
            public boolean placeable(int x, int y, int z) { return x == 0 && z == 0 && y == 64; }
        };
        var start = new BotNavigator.Cell(0, 64, 0);
        var goal = new BotNavigator.Cell(0, 65, 0);
        var rejected = Set.of(new BotNavigator.ActionKey(goal, BotNavigator.Action.PILLAR));
        var search = new BotNavigator.RouteSearch(terrain, start, Set.of(goal), false, true, rejected);
        assertNotNull(search.advance(96));
        assertTrue(search.reached());
        assertEquals(BotNavigator.Action.SWIM, search.actions().get(goal));
    }
}
