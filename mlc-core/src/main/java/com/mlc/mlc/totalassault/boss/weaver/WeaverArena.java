package com.mlc.mlc.totalassault.boss.weaver;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Mannequin;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 在出生点附近按实际地形寻路，石柱升起或消失后重新规划。 */
final class WeaverArena {
    private static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
    private final Location spawn;
    private final Map<Mannequin, Route> routes = new HashMap<>();

    WeaverArena(Location spawn) { this.spawn = spawn; }

    private static final int MAX_DROP = 3;
    private static final Vector DOWN = new Vector(0, -1, 0);

    // 取碰撞面高度，支持台阶、楼梯等非整格地面。没有落脚点时不主动走入深坑。
    private static double floor(Location at, double clearance, double drop) {
        var hit = at.getWorld().rayTraceBlocks(at.clone().add(0, clearance, 0), DOWN,
                clearance + drop + .01, FluidCollisionMode.NEVER, false);
        return hit == null ? Double.NaN : hit.getHitPosition().getY();
    }

    Location groundTarget(Location at, Location fallback) {
        if (at.getWorld() != spawn.getWorld() || at.distanceSquared(spawn) > 32 * 32) return fallback;
        double y = floor(at, .1, 6);
        if (!Double.isFinite(y)) return fallback;
        Location result = at.clone();
        result.setY(y);
        return result;
    }

    record Temple(Location center, List<Block> bases, int clearSites) {}

    // 出生点可能在靠墙的高台上。优先找能容纳完整柱环的平地，按极角保留柱序。
    Temple temple(Location current, double radius) {
        Location start = spawn.getBlock().getLocation().add(.5, 0, .5);
        Temple best = betterTemple(null, start, radius);
        for (int distance = 1; distance <= 12; distance++) {
            for (BlockFace side : SIDES) {
                if (best != null && best.clearSites() == 8) return best;
                best = betterTemple(best, start.clone().add(side.getModX() * distance, 0,
                        side.getModZ() * distance), radius);
            }
        }
        best = betterTemple(best, current, radius);
        // 低顶场地仍在蛛王脚下结阵，落砸时单独检查飞行空间。
        return best != null ? best : planTemple(current.clone(), radius);
    }

    private Temple betterTemple(Temple best, Location probe, double radius) {
        Location center = groundTarget(probe, null);
        if (center == null || !clear(center)) return best;
        for (int dy = 2; dy <= 6; dy += 2) {
            if (!clear(center.clone().add(0, dy, 0))) return best;
        }
        Temple plan = planTemple(center, radius);
        return best == null || plan.clearSites() > best.clearSites() ? plan : best;
    }

    static Temple planTemple(Location center, double radius) {
        List<Block> bases = new ArrayList<>(8);
        int clearSites = 0;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            Block base = center.clone().add(radius * Math.cos(angle), 0, radius * Math.sin(angle)).getBlock();
            bases.add(base);
            if (canRaise(base)) clearSites++;
        }
        return new Temple(center, List.copyOf(bases), clearSites);
    }

    static boolean canRaise(Block base) {
        return base.getRelative(BlockFace.DOWN).isSolid() && base.getType() == Material.AIR
                && base.getRelative(BlockFace.UP).getType() == Material.AIR
                && base.getRelative(BlockFace.UP, 2).getType() == Material.AIR;
    }

    boolean safe(Location at) {
        if (at.getWorld() != spawn.getWorld() || at.distanceSquared(spawn) > 32 * 32) return false;
        Block b = at.getBlock();
        return b.isPassable() && !b.isLiquid() && b.getRelative(BlockFace.UP).isPassable()
                && b.getRelative(BlockFace.DOWN).isSolid();
    }

    private boolean clear(Location at) {
        for (double dx : new double[]{-.3, .3}) for (double dz : new double[]{-.3, .3}) {
            Block b = at.clone().add(dx, 0, dz).getBlock();
            if (!b.isPassable() || !b.getRelative(BlockFace.UP).isPassable()) return false;
        }
        return true;
    }

    Location path(Location from, Location to, double limit) {
        double length = from.distance(to);
        int steps = (int) Math.ceil(Math.min(length, limit) * 4);
        Location end = from.clone();
        for (int i = 1; i <= steps; i++) {
            Location at = WeaverSkills.between(from, to, Math.min(1, limit / length) * i / steps);
            if (!safe(at) || !clear(at)) break;
            end = at;
        }
        return end;
    }

    double jumpHeight(Location start, Location end) {
        // 模型 root 动画自身抬升 1.5 格，实体再补足抛物线位移。
        for (double height : new double[]{1.5, 1, .5}) {
            boolean open = true;
            for (int i = 1; i <= 32; i++) {
                Location sample = WeaverSkills.jump(start, end, i / 32.0, height);
                if (!clear(sample) || !clear(sample.clone().add(0, 1.5, 0))) {
                    open = false;
                    break;
                }
            }
            if (open) return height;
        }
        return 0;
    }

    void invalidate() { routes.clear(); }
    void forget(Mannequin mob) { routes.remove(mob); }

    private record Route(ArrayDeque<Location> points, int expires) {}

    // 只在上台阶时抬高落脚点。下坡保留当前高度，让服务端重力接管下落。
    private boolean walk(Mannequin mob, Location from, Location goal, double speed) {
        Vector delta = goal.toVector().subtract(from.toVector()).setY(0);
        if (delta.lengthSquared() < 1e-8) return false;
        if (delta.lengthSquared() > speed * speed) delta.normalize().multiply(speed);
        Location next = from.clone().add(delta);
        if (next.distanceSquared(spawn) > 32 * 32) return false;
        double y = Double.NEGATIVE_INFINITY;
        for (double dx : new double[]{-.299, .299}) for (double dz : new double[]{-.299, .299}) {
            double surface = floor(next.clone().add(dx, 0, dz), 1.01, MAX_DROP);
            if (Double.isFinite(surface)) y = Math.max(y, surface);
        }
        if (!Double.isFinite(y) || y > from.getY() + 1.001 || y < from.getY() - MAX_DROP) return false;
        if (y > next.getY()) {
            Location raised = from.clone();
            raised.setY(y);
            if (mob.collidesAt(raised)) return false;
            next.setY(y);
        }
        return !next.getBlock().isLiquid() && !mob.collidesAt(next) && mob.teleport(next);
    }

    static boolean grounded(Mannequin mob) {
        // 刚传送到落点时服务端可能还没刷新 onGround。
        return mob.isOnGround() || mob.collidesAt(mob.getLocation().subtract(0, .03, 0));
    }

    boolean localStep(Mannequin mob, Location goal, double speed) {
        return grounded(mob) && walk(mob, mob.getLocation(), goal, speed);
    }

    boolean step(Mannequin mob, Location goal, double speed, int age) {
        if (!grounded(mob)) return false;
        Location from = mob.getLocation();
        Route route = routes.get(mob);
        if (route != null && age >= route.expires) {
            forget(mob);
            route = null;
        }
        if (route == null) {
            if (walk(mob, from, goal, speed)) return true;
            route = new Route(detour(from, goal), age + 24);
            routes.put(mob, route);
        }
        var points = route.points;
        while (!points.isEmpty() && Math.hypot(from.getX() - points.peek().getX(),
                from.getZ() - points.peek().getZ()) < .1) points.remove();
        if (points.isEmpty()) return false;
        return walk(mob, from, points.peek(), speed);
    }

    private Block neighbor(Block current, BlockFace face) {
        Block next = current.getRelative(face);
        if (!next.isPassable()) {
            if (!current.getRelative(BlockFace.UP, 2).isPassable()) return null;
            next = next.getRelative(BlockFace.UP);
        } else {
            for (int i = 0; i < MAX_DROP && next.getRelative(BlockFace.DOWN).isPassable(); i++) {
                next = next.getRelative(BlockFace.DOWN);
            }
        }
        return safe(next.getLocation().add(.5, 0, .5)) ? next : null;
    }

    // 仅被挡住时进行局部广度搜索，限制每次访问的格数，避免隔墙反复直撞。
    private ArrayDeque<Location> detour(Location from, Location goal) {
        Block first = from.getBlock(), best = first;
        Map<Block, Block> previous = new HashMap<>();
        ArrayDeque<Block> queue = new ArrayDeque<>();
        previous.put(first, first);
        queue.add(first);
        double distance = Double.MAX_VALUE;
        while (!queue.isEmpty() && previous.size() < 160) {
            Block b = queue.remove();
            double d = b.getLocation().add(.5, 0, .5).distanceSquared(goal);
            if (d < distance) { best = b; distance = d; }
            if (b.equals(goal.getBlock())) break;
            for (BlockFace face : SIDES) {
                Block next = neighbor(b, face);
                if (next == null || previous.containsKey(next)) continue;
                previous.put(next, b);
                queue.add(next);
            }
        }
        ArrayDeque<Location> points = new ArrayDeque<>();
        for (Block b = best; ; b = previous.get(b)) {
            Location at = b.getLocation().add(.5, 0, .5);
            points.addFirst(at);
            if (b.equals(first)) return points;
        }
    }

    record Wall(Location base, double height, BlockFace face) {
        boolean supported(Location at) {
            Block contact = at.getBlock().getRelative(face);
            return contact.isSolid() && contact.getRelative(BlockFace.UP).isSolid();
        }
    }

    Wall findWall(Location from) {
        // 按方形边界逐格向外检查，不漏掉斜向的单格墙面。
        Block start = from.getBlock();
        for (int radius = 0; radius <= 20; radius++) {
            for (int i = 0; i < Math.max(1, 8 * radius); i++) {
                int edge = radius == 0 ? 0 : i / (2 * radius);
                int along = radius == 0 ? 0 : i % (2 * radius) - radius;
                int dx = switch (edge) { case 0 -> along; case 1 -> radius; case 2 -> -along; default -> -radius; };
                int dz = switch (edge) { case 0 -> -radius; case 1 -> along; case 2 -> radius; default -> -along; };
                if (dx * dx + dz * dz > 400) continue;
                Block b = start.getRelative(dx, 0, dz);
                if (!b.isPassable()) continue;
                for (BlockFace face : SIDES) {
                    if (!b.getRelative(face).isSolid()) continue;
                    int height = 0;
                    while (height < 7) {
                        Block cell = b.getRelative(BlockFace.UP, height);
                        if (!cell.isPassable() || !cell.getRelative(face).isSolid()) break;
                        height++;
                    }
                    if (height < 4) continue;
                    Location base = b.getLocation().add(.5, 0, .5).setDirection(face.getDirection());
                    base.setY(from.getY());
                    if (!safe(base) || path(from, base, 21).distanceSquared(base) > .001) continue;
                    return new Wall(base, Math.min(4, height - 2), face);
                }
            }
        }
        return null;
    }
}
