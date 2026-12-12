package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.navigation.NavigationController;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** One bounded excavation per goal. Pick the next column from terrain safety, never from buried ore. */
final class AiMinePlan {
    private static final BlockFace[] CARDINAL = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final BlockFace[] SIDES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH,
            BlockFace.EAST, BlockFace.WEST};
    private static final Map<String, Integer> LEVELS = Map.of(
            "COAL_ORE", 64, "IRON_ORE", 16, "COPPER_ORE", 48, "GOLD_ORE", -16,
            "REDSTONE_ORE", -54, "DIAMOND_ORE", -54, "LAPIS_ORE", 0, "EMERALD_ORE", 96);

    private final String resource;
    private final int limit;
    private final int level;
    private final int initialStone;
    private final UUID world;
    private final Set<Long> visited = new HashSet<>();
    private final Map<String, Long> unavailable;
    private int heading, steps, horizontal;
    private Block origin, next, mining;
    private Material expected;
    private float progress;
    private long movingSince;
    private AiPerception.BlockSeen discovery;

    static boolean supports(String key) { return LEVELS.containsKey(key); }

    AiMinePlan(Player bot, String resource, int limit, Map<String, Long> unavailable) {
        this.resource = resource;
        initialStone = AiResourceHelper.countResourceInInventory(bot,"STONE");
        this.limit = Math.clamp(limit, 1, 160);
        this.unavailable = unavailable;
        world = bot.getWorld().getUID();
        int preferred = LEVELS.getOrDefault(resource, Integer.MIN_VALUE);
        // Coal and emerald may already be below their preferred level at a surface entrance.
        if (bot.getLocation().getBlock().getLightFromSky() > 0)
            preferred = Math.min(preferred, bot.getLocation().getBlockY() - 4);
        level = Math.max(bot.getWorld().getMinHeight() + 6, preferred);
        heading = Math.floorMod(Math.round(bot.getYaw() / 90f) + 2, 4);
    }

    long timeoutTicks() {
        return Math.max(6_000L, (limit - steps) * 120L);
    }

    String resource() { return resource; }
    String description() { return resource + " targetY=" + level + " steps=" + steps + "/" + limit; }
    AiPerception.BlockSeen discovery() { return discovery; }

    void resume() {
        origin = next = mining = null;
        movingSince = 0;
        progress = 0;
        discovery = null;
    }

    private static long column(Block block) {
        return ((long) block.getX() << 32) ^ (block.getZ() & 0xffffffffL);
    }

    private static boolean rock(Material type) {
        return switch (type) {
            case STONE, DEEPSLATE, TUFF, GRANITE, ANDESITE, DIORITE, CALCITE, DIRT, GRASS_BLOCK,
                    COARSE_DIRT, ROOTED_DIRT, PODZOL, DRIPSTONE_BLOCK -> true;
            default -> false;
        };
    }

    private static boolean ore(Material type) {
        return type.name().endsWith("_ORE");
    }

    private static boolean safeToOpen(Block block) {
        for (BlockFace face : SIDES) {
            Block neighbor = block.getRelative(face);
            if (!neighbor.getWorld().isChunkLoaded(neighbor.getX() >> 4, neighbor.getZ() >> 4)) return false;
            Material type = neighbor.getType();
            if (neighbor.isLiquid() || type == Material.BUBBLE_COLUMN || type == Material.POWDER_SNOW
                    || type == Material.FIRE || type == Material.SOUL_FIRE
                    || neighbor.getBlockData() instanceof Waterlogged wet && wet.isWaterlogged()) return false;
            if (face == BlockFace.UP && !type.isAir() && !rock(type) && !ore(type)) return false;
        }
        return true;
    }

    private boolean safeColumn(Block feet) {
        var w = feet.getWorld();
        if (feet.getY() <= w.getMinHeight() + 1 || origin.getY() + 2 >= w.getMaxHeight()
                || !w.isChunkLoaded(feet.getX() >> 4, feet.getZ() >> 4)
                || !w.getWorldBorder().isInside(feet.getLocation().add(.5, 0, .5))) return false;
        // Keep the floor intact and leave enough headroom to climb the stairs in reverse.
        Material floor = feet.getRelative(BlockFace.DOWN).getType();
        if (!rock(floor) && !ore(floor)) return false;
        for (int y = origin.getY() + 1; y >= feet.getY(); y--) {
            Block cell = feet.getRelative(0, y - feet.getY(), 0);
            if (cell.getType().isAir()) continue;
            // Never steer toward hidden ore. It counts as solid terrain until physically exposed.
            if ((!rock(cell.getType()) && !ore(cell.getType())) || !safeToOpen(cell)) return false;
        }
        return true;
    }

    private Block chooseColumn() {
        int drop = origin.getY() > level ? 1 : 0;
        // At depth, sweep parallel galleries eight blocks long with three-block connectors.
        int segment = horizontal % 22;
        int sweep = drop != 0 || !supports(resource) ? 0 : switch (segment) {
            case 8, 11 -> 1;
            case 19, 0 -> horizontal == 0 ? 0 : -1;
            default -> 0;
        };
        // Prefer a straight stair. Try either side before allowing a level bypass.
        for (int dy = drop; dy >= 0; dy--) {
            for (int turn : new int[]{0, 1, -1}) {
                int dir = Math.floorMod(heading + sweep + turn, 4);
                Block feet = origin.getRelative(CARDINAL[dir]).getRelative(0, -dy, 0);
                if (visited.contains(column(feet)) || !safeColumn(feet)) continue;
                heading = dir;
                return feet;
            }
        }
        return null;
    }

    private AiPerception.BlockSeen exposed(Player bot) {
        if (!supports(resource) && !"STONE".equals(resource)) return null;
        Location eye = bot.getEyeLocation();
        long now = System.currentTimeMillis();
        for (BlockFace face : CARDINAL) for (int dy = 1; dy >= -1; dy--) {
            Block block = origin.getRelative(face).getRelative(0, dy, 0);
            if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) continue;
            if (!AiResourceHelper.matchesBlock(block.getType(), resource)
                    || !AiPerception.visibleBlockAnyFace(eye, block) || !safeToOpen(block)) continue;
            var seen = new AiPerception.BlockSeen(block.getType().name(), block.getX(), block.getY(), block.getZ(),
                    eye.distance(block.getLocation().add(.5,.5,.5)), "tunnel", true, false);
            if (AiResourceHelper.available(bot, seen, unavailable, now)) return seen;
        }
        return null;
    }

    record Progress(UUID world, String resource, int steps, int heading, int horizontal, Set<Long> visited) { }

    Progress progress() {
        return new Progress(world,resource,steps,heading,horizontal,Set.copyOf(visited));
    }

    void restore(Progress saved) {
        if (saved == null || !world.equals(saved.world()) || !resource.equals(saved.resource())) return;
        steps = Math.clamp(saved.steps(),0,limit);
        heading = Math.floorMod(saved.heading(),4);
        horizontal = Math.clamp(saved.horizontal(),0,steps);
        visited.addAll(saved.visited());
    }

    private boolean hasPickaxe(Player bot) {
        return AiGoalManager.tier(bot,false) >= Math.max(1,AiGoalManager.required(resource));
    }

    /** Null means the task is still running. All block writes go through Player.breakBlock. */
    String tick(Player bot, NavigationController motion, Consumer<Location> look, long tick) {
        if (!world.equals(bot.getWorld().getUID()) || bot.isInWater() || bot.isInLava()) return "TUNNEL_UNSAFE";
        if (bot.getHealth() <= 6 || bot.getFoodLevel() <= 6) return "TUNNEL_LOW_VITALS";
        Location at = bot.getLocation();
        if (origin == null) {
            if (!motion.isOnGround()) return "TUNNEL_UNSTABLE";
            origin = at.getBlock();
            visited.add(column(origin));
        }
        if (at.distanceSquared(origin.getLocation().add(.5,0,.5)) > 6) return "TUNNEL_DISPLACED";
        if (next == null) {
            if (!hasPickaxe(bot)) return "TUNNEL_NEEDS_PICKAXE";
            discovery = exposed(bot);
            if (discovery != null) return "ORE_EXPOSED";
            if ("STONE".equals(resource) && steps > 0 && AiResourceHelper.countResourceInInventory(bot,resource) > initialStone) return "TUNNEL_COMPLETE";
            if (steps >= limit) return "STAIRS".equals(resource) ? "TUNNEL_COMPLETE" : "TUNNEL_SEARCH_LIMIT";
            next = chooseColumn();
            if (next == null) return "TUNNEL_NO_SAFE_ROUTE";
        }
        if (!safeColumn(next)) return "TUNNEL_CHANGED";
        if (movingSince != 0 && (!next.getType().isAir() || !next.getRelative(BlockFace.UP).getType().isAir()))
            return "TUNNEL_CHANGED";
        if (movingSince == 0) {
            motion.steer(new Vector(), false);
            if (!motion.isOnGround() || !at.getBlock().equals(origin)) return "TUNNEL_DISPLACED";
            for (int y = origin.getY() + 1; y >= next.getY(); y--) {
                Block cell = next.getRelative(0, y - next.getY(), 0);
                if (cell.getType().isAir()) continue;
                if (!AiBlockAccess.reachable(bot.getEyeLocation(), cell)) return "TUNNEL_OBSTRUCTED";
                if (ore(cell.getType())) {
                    discovery = exposed(bot);
                    if (discovery != null) return "ORE_EXPOSED";
                    // Leave unrelated or unharvestable ore untouched and choose another direction.
                    visited.add(column(next));
                    next = null;
                    return null;
                }
                if (mining == null) {
                    if (!hasPickaxe(bot)) return "TUNNEL_NEEDS_PICKAXE";
                    mining = cell;
                    expected = cell.getType();
                    AiBody.equipBestTool(bot, cell);
                    if (!AiInventoryCapacity.canGather(bot, cell)) return "INVENTORY_FULL_OR_NO_DROPS";
                }
                if (!cell.equals(mining) || cell.getType() != expected) return "TUNNEL_CHANGED";
                look.accept(cell.getLocation().add(.5,.5,.5));
                float speed = cell.getBreakSpeed(bot);
                if (!Float.isFinite(speed) || speed <= 0) return "TUNNEL_CANNOT_BREAK";
                progress += Math.min(1, speed);
                if (tick % 5 == 0) bot.swingMainHand();
                if (progress < 1) return null;
                if (!AiInventoryCapacity.canGather(bot, cell)) return "INVENTORY_FULL_OR_NO_DROPS";
                var above = org.bukkit.util.BoundingBox.of(cell).shift(0, 1, 0);
                if (!bot.getWorld().getNearbyEntities(above, e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty())
                    return "TUNNEL_OCCUPIED";
                if (!motion.breakBlock(cell) || !cell.getType().isAir()) return "TUNNEL_BREAK_DENIED";
                mining = null;
                progress = 0;
                discovery = exposed(bot);
                return discovery != null ? "ORE_EXPOSED" : null;
            }
            movingSince = tick;
        }
        if (tick - movingSince > 50) return "TUNNEL_STUCK";
        Location center = next.getLocation().add(.5, 0, .5);
        Vector delta = center.toVector().subtract(at.toVector()).setY(0);
        if (delta.lengthSquared() <= .04) {
            motion.steer(new Vector(), false);
            if (motion.isOnGround() && at.getBlock().equals(next)) {
                if (origin.getY() <= level && next.getY() == origin.getY()) horizontal++;
                origin = next;
                visited.add(column(origin));
                next = null;
                movingSince = 0;
                steps++;
            }
        } else {
            look.accept(center.add(0, 1.4, 0));
            motion.steer(delta.multiply(.8), false);
        }
        return null;
    }
}
