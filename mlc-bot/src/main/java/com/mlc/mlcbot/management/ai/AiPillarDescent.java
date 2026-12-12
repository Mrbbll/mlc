package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.navigation.NavigationController;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** A single-column descent. Validate the whole column before removing even the top block. */
final class AiPillarDescent {
    private final Block top;
    private final List<Material> layers;
    private final Material base;
    private int removed;
    private float progress;
    private long landedBy;

    private AiPillarDescent(Block top, List<Material> layers, Material base) {
        this.top = top;
        this.layers = layers;
        this.base = base;
    }

    private static boolean removable(Material type) {
        return switch (type) {
            case DIRT, COARSE_DIRT, GRASS_BLOCK, STONE, COBBLESTONE, DEEPSLATE, COBBLED_DEEPSLATE,
                    NETHERRACK, TUFF, ANDESITE, DIORITE, GRANITE, END_STONE -> true;
            default -> type.name().endsWith("_PLANKS");
        };
    }

    private static boolean solidFloor(Material type) {
        return removable(type) || type == Material.BEDROCK || type == Material.STONE_BRICKS;
    }

    // All eight sides must be clear. A roof, platform or cliff edge is not a pillar.
    private static boolean isolated(Block layer) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) continue;
            Block side = layer.getRelative(dx, 0, dz);
            if (!side.getLocation().isChunkLoaded() || !side.getType().isAir()) return false;
        }
        return true;
    }

    private static boolean exit(Block base) {
        if (!solidFloor(base.getType())) return false;
        for (var face : List.of(org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.EAST,
                org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.WEST)) {
            Block floor = base.getRelative(face);
            if (!floor.getLocation().isChunkLoaded() || !solidFloor(floor.getType())) continue;
            if (floor.getRelative(0, 1, 0).getType().isAir() && floor.getRelative(0, 2, 0).getType().isAir()
                    && floor.getWorld().getWorldBorder().isInside(floor.getLocation().add(.5, 1, .5))) return true;
        }
        return false;
    }

    static AiPillarDescent plan(Player bot, int limit) {
        if (limit <= 0 || bot.isInWater() || bot.isInLava() || bot.isInsideVehicle() || bot.isFlying()) return null;
        Block top = bot.getLocation().getBlock().getRelative(0, -1, 0);
        if (!removable(top.getType()) || !isolated(top)) return null;
        var layers = new ArrayList<Material>();
        Block block = top;
        while (layers.size() < limit && block.getY() > block.getWorld().getMinHeight()) {
            if (!removable(block.getType()) || !isolated(block)) return null;
            layers.add(block.getType());
            block = block.getRelative(0, -1, 0);
            if (exit(block)) return new AiPillarDescent(top, layers, block.getType());
        }
        return null;
    }

    int remaining() { return layers.size() - removed; }
    String description() { return "DESCEND " + removed + "/" + layers.size(); }

    /** Null while steering, digging or waiting for the next actual landing. */
    String tick(Player bot, NavigationController motion, Consumer<Location> look, long tick) {
        Location at = bot.getLocation();
        if (!top.getWorld().equals(at.getWorld()) || at.getBlockX() != top.getX() || at.getBlockZ() != top.getZ()
                || bot.isInWater() || bot.isInLava() || bot.isInsideVehicle() || bot.isFlying()) return "PILLAR_DISPLACED";
        motion.setSprinting(false);
        motion.steer(new Vector(), false);
        if (!motion.isOnGround()) {
            if (landedBy == 0) landedBy = tick + 20;
            return tick > landedBy ? "PILLAR_LANDING_FAILED" : null;
        }
        landedBy = 0;
        Block layer = top.getRelative(0, -removed, 0);
        if (Math.abs(at.getY() - layer.getY() - 1) > .05) return "PILLAR_DISPLACED";
        Block floor = top.getRelative(0, -layers.size(), 0);
        if (floor.getType() != base || !exit(floor)) return "PILLAR_CHANGED";
        if (removed == layers.size()) return "PILLAR_DESCENDED";
        Block below = layer.getRelative(0, -1, 0);
        Material support = removed + 1 == layers.size() ? base : layers.get(removed + 1);
        if (!isolated(layer) || layer.getType() != layers.get(removed) || below.getType() != support
                || !bot.getWorld().getWorldBorder().isInside(at)) return "PILLAR_CHANGED";
        Location center = layer.getLocation().add(.5, .5, .5);
        Vector offset = center.toVector().subtract(at.toVector()).setY(0);
        if (offset.lengthSquared() > .025) {
            motion.steer(offset.multiply(.65), false);
            progress = 0;
            return null;
        }
        if (!bot.getWorld().getNearbyEntities(org.bukkit.util.BoundingBox.of(layer).shift(0, 1, 0),
                e -> e instanceof org.bukkit.entity.LivingEntity && !e.equals(bot)).isEmpty())
            return "PILLAR_OCCUPIED";
        look.accept(center);
        if (!AiBlockAccess.reachable(bot.getEyeLocation(), layer)) return "PILLAR_OBSTRUCTED";
        if (progress == 0) {
            AiBody.equipBestTool(bot, layer);
            if (!AiInventoryCapacity.canGather(bot, layer)) return "PILLAR_TOOL_OR_SPACE";
        }
        float speed = layer.getBreakSpeed(bot);
        if (!Float.isFinite(speed) || speed <= 0) return "PILLAR_CANNOT_BREAK";
        if (tick % 5 == 0) bot.swingMainHand();
        progress += Math.min(1, speed);
        if (progress < 1) return null;
        if (!AiInventoryCapacity.canGather(bot, layer)) return "PILLAR_TOOL_OR_SPACE";
        if (!motion.breakBlock(layer) || !layer.getType().isAir()) return "PILLAR_BREAK_DENIED";
        removed++;
        progress = 0;
        landedBy = tick + 20;
        return null;
    }
}
