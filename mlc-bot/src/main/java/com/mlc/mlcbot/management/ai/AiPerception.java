package com.mlc.mlcbot.management.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.FluidCollisionMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** Main-thread snapshot. Only immutable primitives and strings leave the server thread. */
final class AiPerception {
    record Seen(String id, String name, String kind, double distance, String direction, String held, boolean hostile, boolean admin) { }
    record BlockSeen(String material, int x, int y, int z, double distance, String direction, boolean visible, boolean underwater) {
        BlockSeen(String material, int x, int y, int z, double distance, String direction, boolean visible) {
            this(material, x, y, z, distance, direction, visible, false);
        }
    }
    record Snapshot(String name, double health, double maxHealth, int hunger, String heldItem, String offHandItem, List<String> inventory,
                    String biome, String time, boolean storm, String task, List<Seen> entities, List<BlockSeen> blocks,
                    String world, int x, int height, int z, int emptySlots, List<String> equipment, List<String> tools,
                    int air, boolean onFire, boolean dropAhead, boolean overheadBlocked, float yaw, float pitch) { }

    static Snapshot capture(Player bot, String task, double configuredRadius) {
        return capture(bot, task, configuredRadius, true);
    }
    static Snapshot capture(Player bot, String task, double configuredRadius, boolean includeBlocks) {
        double radius = Math.min(64, Math.max(4, configuredRadius));
        Location eye = bot.getEyeLocation();
        List<Seen> seen = new ArrayList<>();
        List<Entity> candidates = new ArrayList<>(bot.getNearbyEntities(radius, radius, radius));
        candidates.removeIf(entity -> (!(entity instanceof LivingEntity) && !(entity instanceof Item)) || entity.equals(bot) || !entity.isValid());
        candidates.sort(Comparator.comparingDouble(entity -> entity.getLocation().distanceSquared(eye)));
        int examined = 0;
        for (Entity entity : candidates) {
            if (++examined > 64) break;
            Location target = entity instanceof LivingEntity living ? living.getEyeLocation() : entity.getLocation().add(0, .15, 0);
            Vector delta = target.toVector().subtract(eye.toVector());
            double distance = delta.length();
            if (distance > radius || distance < 0.01) continue;
            if (!visible(eye, target)) continue;
            String name = entity instanceof Player player ? player.getName()
                    : entity instanceof Item item ? "ITEM:" + item.getItemStack().getType().name() : entity.getType().name();
            String held = entity instanceof Player player ? player.getInventory().getItemInMainHand().getType().name() : "";
            boolean admin = entity instanceof Player player && (player.isOp() || player.hasPermission("mlc.op"));
            seen.add(new Seen(entity.getUniqueId().toString(), name, entity.getType().name(),
                    Math.round(distance * 10.0) / 10.0, direction(eye, delta), held, entity instanceof Monster, admin));
            if (seen.size() >= 20) break;
        }
        List<BlockSeen> blocks = includeBlocks ? visibleSurfaceBlocks(eye, radius) : List.of();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (var item : bot.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) continue;
            String name = item.getType().name();
            if (counts.containsKey(name) || counts.size() < 20) counts.merge(name, item.getAmount(), Integer::sum);
        }
        int emptySlots = 0;
        List<String> tools = new ArrayList<>();
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) { emptySlots++; continue; }
            String type = item.getType().name();
            if ((type.endsWith("_PICKAXE") || type.endsWith("_AXE") || type.endsWith("_SHOVEL") || type.endsWith("_SWORD")) && tools.size() < 12)
                tools.add(heldDescription(item));
        }
        List<String> equipment = new ArrayList<>();
        for (ItemStack item : bot.getInventory().getArmorContents()) {
            equipment.add(item == null || item.getType().isAir() ? "EMPTY" : heldDescription(item));
        }
        List<String> inventory = counts.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue()).toList();
        long time = bot.getWorld().getTime();
        String timeOfDay = time < 1000 || time >= 23000 ? "SUNRISE" : time < 11000 ? "DAY" : time < 13000 ? "SUNSET" : "NIGHT";
        var maxHealth = bot.getAttribute(Attribute.MAX_HEALTH);
        return new Snapshot(bot.getName(), bot.getHealth(), maxHealth == null ? 20 : maxHealth.getValue(), bot.getFoodLevel(),
                heldDescription(bot.getInventory().getItemInMainHand()), heldDescription(bot.getInventory().getItemInOffHand()),
                List.copyOf(inventory), bot.getLocation().getBlock().getBiome().toString(),
                timeOfDay, bot.getWorld().hasStorm(), task, List.copyOf(seen), List.copyOf(blocks),
                bot.getWorld().getName(), bot.getLocation().getBlockX(), bot.getLocation().getBlockY(),
                bot.getLocation().getBlockZ(), emptySlots, List.copyOf(equipment),
                List.copyOf(tools), bot.getRemainingAir(), bot.getFireTicks() > 0, dropAhead(bot),
                bot.getWorld().getHighestBlockYAt(bot.getLocation()) > bot.getEyeLocation().getBlockY(), eye.getYaw(), eye.getPitch());
    }
    /** Enumerates visible surfaces in the forward 3-D hemisphere, in loaded chunks only. */
    static List<BlockSeen> visibleSurfaceBlocks(Location eye, double radius) {
        var world = eye.getWorld();
        Vector forward = eye.getDirection().normalize();
        int extent = (int) Math.ceil(radius);
        int minY = Math.max(world.getMinHeight(), eye.getBlockY() - extent);
        int maxY = Math.min(world.getMaxHeight() - 1, eye.getBlockY() + extent);
        double limit = radius * radius;
        List<BlockSeen> result = new ArrayList<>();
        for (int x = eye.getBlockX() - extent; x <= eye.getBlockX() + extent; x++) {
            for (int z = eye.getBlockZ() - extent; z <= eye.getBlockZ() + extent; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = minY; y <= maxY; y++) {
                    double dx = x + .5 - eye.getX(), dy = y + .5 - eye.getY(), dz = z + .5 - eye.getZ();
                    // A block near the hemisphere edge may still have a visible front-facing face.
                    if (dx * dx + dy * dy + dz * dz > (radius + .87) * (radius + .87)
                            || forward.getX() * dx + forward.getY() * dy + forward.getZ() * dz < -.87) continue;
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType().isAir() || !hasExposedSurface(block)) continue;
                    RayTraceResult hit = visibleSurface(eye, block, forward, limit);
                    if (hit == null) continue;
                    Vector delta = hit.getHitPosition().clone().subtract(eye.toVector());
                    result.add(new BlockSeen(block.getType().name(), x, y, z,
                            Math.round(delta.length() * 10.0) / 10.0, direction(eye, delta), true, underwater(block, hit.getHitBlockFace())));
                }
            }
        }
        result.sort(Comparator.comparingDouble(BlockSeen::distance).thenComparingInt(BlockSeen::x)
                .thenComparingInt(BlockSeen::y).thenComparingInt(BlockSeen::z));
        return List.copyOf(result);
    }

    private static boolean hasExposedSurface(Block block) {
        boolean fluid = isWater(block.getType());
        for (org.bukkit.block.BlockFace face : new org.bukkit.block.BlockFace[]{
                org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN, org.bukkit.block.BlockFace.NORTH,
                org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST}) {
            Block adjacent = block.getRelative(face);
            if (adjacent.getY() < block.getWorld().getMinHeight() || adjacent.getY() >= block.getWorld().getMaxHeight()
                    || !block.getWorld().isChunkLoaded(adjacent.getX() >> 4, adjacent.getZ() >> 4)) continue;
            if (fluid ? adjacent.getType().isAir() : adjacent.isPassable() || isWater(adjacent.getType())
                    || transparentForVision(adjacent.getType())) return true;
        }
        return false;
    }
    private static RayTraceResult visibleSurface(Location eye, Block block, Vector forward, double radiusSquared) {
        Location base = block.getLocation();
        double[][] points = {{.5,.5,.5},{.5,.99,.5},{.5,.01,.5},{.99,.5,.5},{.01,.5,.5},{.5,.5,.99},{.5,.5,.01}};
        for (double[] point : points) {
            Location target = base.clone().add(point[0], point[1], point[2]);
            Vector delta = target.toVector().subtract(eye.toVector());
            double distanceSquared = delta.lengthSquared();
            if (distanceSquared < .0001 || distanceSquared > radiusSquared || forward.dot(delta) < -1e-9) continue;
            double distance = Math.sqrt(distanceSquared);
            Vector ray = delta.multiply(1.0 / distance);
            if (loadedDistance(eye, ray, distance) + .001 < distance) continue;
            RayTraceResult hit = traceVisibleSurface(eye, ray, distance + .001, block);
            if (hit != null) return hit;
        }
        return null;
    }
    /** Water and glass are transparent to vision; lava and opaque blocks still occlude it. */
    static RayTraceResult traceVisibleSurface(Location eye, Vector ray, double distance, Block target) {
        RayTraceResult hit = traceVision(eye, ray, distance, target);
        return hit != null && target.equals(hit.getHitBlock()) ? hit : null;
    }

    private static RayTraceResult traceVision(Location eye, Vector ray, double distance, Block target) {
        double travelled = 0;
        int budget = Math.max(8, (int) Math.ceil(distance * 4) + 8);
        for (int i = 0; i < budget && travelled < distance; i++) {
            Location from = eye.clone().add(ray.clone().multiply(travelled));
            RayTraceResult hit = eye.getWorld().rayTraceBlocks(from, ray, distance - travelled, FluidCollisionMode.ALWAYS, false);
            if (hit == null || hit.getHitBlock() == null) return null;
            Block obstruction = hit.getHitBlock();
            if (obstruction.equals(target)) return hit;
            if (!isWater(obstruction.getType()) && !transparentForVision(obstruction.getType())) return hit;
            double exit = Double.POSITIVE_INFINITY;
            if (Math.abs(ray.getX()) > 1e-12) exit = Math.min(exit, ((ray.getX() > 0 ? obstruction.getX() + 1.0 : obstruction.getX()) - eye.getX()) / ray.getX());
            if (Math.abs(ray.getY()) > 1e-12) exit = Math.min(exit, ((ray.getY() > 0 ? obstruction.getY() + 1.0 : obstruction.getY()) - eye.getY()) / ray.getY());
            if (Math.abs(ray.getZ()) > 1e-12) exit = Math.min(exit, ((ray.getZ() > 0 ? obstruction.getZ() + 1.0 : obstruction.getZ()) - eye.getZ()) / ray.getZ());
            if (!Double.isFinite(exit)) return null;
            travelled = Math.max(travelled + .0001, exit + .0001);
        }
        return null;
    }
    private static boolean transparentForVision(Material type) {
        String name = type.name();
        return type == Material.GLASS || type == Material.GLASS_PANE || type == Material.ICE
                || name.endsWith("_STAINED_GLASS") || name.endsWith("_STAINED_GLASS_PANE");
    }

    private static boolean underwater(Block block, org.bukkit.block.BlockFace face) {
        if (isWater(block.getType())) return true;
        if (block.getBlockData() instanceof org.bukkit.block.data.Waterlogged waterlogged && waterlogged.isWaterlogged()) return true;
        if (face == null) return false;
        Block adjacent = block.getRelative(face);
        return adjacent.getWorld().isChunkLoaded(adjacent.getX() >> 4, adjacent.getZ() >> 4) && isWater(adjacent.getType());
    }
    private static boolean isWater(Material material) { return material == Material.WATER || material == Material.BUBBLE_COLUMN; }
    static boolean inForwardHemisphere(Location eye, Location target) {
        if (!eye.getWorld().equals(target.getWorld())) return false;
        return eye.getDirection().dot(target.toVector().subtract(eye.toVector())) >= -1e-9;
    }

    private static boolean dropAhead(Player bot) {
        Location origin = bot.getLocation();
        Vector forward = origin.getDirection().setY(0);
        if (forward.lengthSquared() < 0.01) return false;
        Location ahead = origin.clone().add(forward.normalize().multiply(1.5));
        int x = ahead.getBlockX(), z = ahead.getBlockZ();
        if (!ahead.getWorld().isChunkLoaded(x >> 4, z >> 4)) return false;
        for (int y = ahead.getBlockY() - 1; y >= ahead.getBlockY() - 4; y--) {
            if (y < ahead.getWorld().getMinHeight()) return true;
            Material material = ahead.getWorld().getBlockAt(x, y, z).getType();
            if (material.isSolid() || material == Material.WATER) return false;
        }
        return true;
    }
    private static boolean notable(Material type) {
        String name = type.name();
        return name.endsWith("_DOOR") || name.endsWith("_FENCE_GATE") || org.bukkit.Tag.BUTTONS.isTagged(type) || type == Material.LEVER
                || name.endsWith("_LOG") || name.endsWith("_ORE") || name.endsWith("_BED")
                || name.endsWith("_SHULKER_BOX")
                || type == Material.STONE || type == Material.CRAFTING_TABLE || type == Material.CHEST
                || type == Material.TRAPPED_CHEST || type == Material.BARREL
                || type == Material.FURNACE || type == Material.BLAST_FURNACE || type == Material.SMOKER
                || type == Material.SAND || type == Material.CLAY || type == Material.GRAVEL
                || type == Material.WATER || type == Material.WHEAT
                || type == Material.CARROTS || type == Material.POTATOES || type == Material.BEETROOTS
                || type == Material.LAVA || type == Material.FIRE
                || type == Material.SOUL_FIRE;
    }
    private static String heldDescription(ItemStack item) {
        int max = item.getType().getMaxDurability();
        if (max <= 0 || !(item.getItemMeta() instanceof Damageable damage)) return item.getType().name();
        int percent = (int) Math.max(0, Math.min(100, Math.round((max - damage.getDamage()) * 100.0 / max)));
        return item.getType().name() + " (durability " + percent + "%)";
    }
    static boolean visible(Location eye, Location target) {
        if (!eye.getWorld().equals(target.getWorld())) return false;
        Vector delta = target.toVector().subtract(eye.toVector());
        double distance = delta.length();
        if (distance < .01) return true;
        Vector direction = delta.normalize();
        if (loadedDistance(eye, direction, distance) + .001 < distance) return false;
        RayTraceResult hit = traceVision(eye, direction, distance, null);
        return hit == null || hit.getHitPosition().distanceSquared(eye.toVector()) >= distance * distance - .1;
    }
    static boolean visibleBlock(Location eye, Block block) {
        Location center = block.getLocation().add(.5, .5, .5);
        return visiblePointOnBlock(eye, block, center);
    }
    static boolean visibleBlockAnyFace(Location eye, Block block) {
        Location base = block.getLocation();
        if (visiblePointOnBlock(eye, block, base.clone().add(.5, .5, .5))) return true;
        double[][] offsets = {
                {.5, .95, .5}, {.5, .05, .5},
                {.95, .5, .5}, {.05, .5, .5},
                {.5, .5, .95}, {.5, .5, .05}
        };
        for (double[] offset : offsets) {
            if (visiblePointOnBlock(eye, block, base.clone().add(offset[0], offset[1], offset[2]))) return true;
        }
        return false;
    }
    private static boolean visiblePointOnBlock(Location eye, Block block, Location target) {
        if (!eye.getWorld().equals(target.getWorld())) return false;
        Vector delta = target.toVector().subtract(eye.toVector());
        double distance = delta.length();
        if (distance < .01) return true;
        Vector direction = delta.normalize();
        if (loadedDistance(eye, direction, distance) + .001 < distance) return false;
        RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, direction, distance, FluidCollisionMode.NEVER, true);
        return hit != null && block.equals(hit.getHitBlock());
    }
    private static double loadedDistance(Location origin, Vector direction, double max) {
        double dx = direction.getX(), dz = direction.getZ();
        int x = origin.getBlockX() >> 4, z = origin.getBlockZ() >> 4;
        int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0, stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double nextX = stepX == 0 ? Double.POSITIVE_INFINITY : ((stepX > 0 ? (x + 1) * 16.0 : x * 16.0) - origin.getX()) / dx;
        double nextZ = stepZ == 0 ? Double.POSITIVE_INFINITY : ((stepZ > 0 ? (z + 1) * 16.0 : z * 16.0) - origin.getZ()) / dz;
        double intervalX = stepX == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dx);
        double intervalZ = stepZ == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dz);
        double entered = 0;
        while (entered <= max) {
            if (!origin.getWorld().isChunkLoaded(x, z)) return Math.max(0, entered - .001);
            double next = Math.min(nextX, nextZ);
            if (next > max || Double.isInfinite(next)) return max;
            if (nextX <= next) { x += stepX; nextX += intervalX; }
            if (nextZ <= next) { z += stepZ; nextZ += intervalZ; }
            entered = Math.max(0, next);
        }
        return max;
    }
    private static String direction(Location eye, Vector delta) {
        Vector horizontal = delta.clone().setY(0);
        if (horizontal.lengthSquared() < 1e-12) return delta.getY() >= 0 ? "above" : "below";
        horizontal.normalize();
        double yaw = Math.toRadians(eye.getYaw());
        Vector forward = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        double forwardDot = forward.dot(horizontal);
        double cross = forward.getX() * horizontal.getZ() - forward.getZ() * horizontal.getX();
        String front = forwardDot >= 0 ? "front" : "back";
        return Math.abs(cross) < .3 ? front : front + (cross < 0 ? "-left" : "-right");
    }
}
