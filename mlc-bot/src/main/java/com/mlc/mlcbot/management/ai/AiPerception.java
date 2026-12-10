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
    record Seen(String id, String name, String kind, double distance, String direction, String held, boolean hostile) { }
    record BlockSeen(String material, int x, int y, int z, double distance, String direction) { }
    record Snapshot(String name, double health, double maxHealth, int hunger, String heldItem, List<String> inventory,
                    String biome, String time, boolean storm, String task, List<Seen> entities, List<BlockSeen> blocks) { }

    static Snapshot capture(Player bot, String task, double configuredRadius) {
        return capture(bot, task, configuredRadius, true);
    }
    static Snapshot capture(Player bot, String task, double configuredRadius, boolean includeBlocks) {
        double radius = Math.min(24, Math.max(1, configuredRadius));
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
            if (distance > radius || distance < 0.01 || eye.getDirection().dot(delta.clone().normalize()) < 0.15
                    || !visible(eye, target)) continue;
            String name = entity instanceof Player player ? player.getName()
                    : entity instanceof Item item ? "ITEM:" + item.getItemStack().getType().name() : entity.getType().name();
            String held = entity instanceof Player player ? player.getInventory().getItemInMainHand().getType().name() : "";
            seen.add(new Seen(entity.getUniqueId().toString(), name, entity.getType().name(),
                    Math.round(distance * 10.0) / 10.0, direction(eye, delta), held, entity instanceof Monster));
            if (seen.size() >= 20) break;
        }
        List<BlockSeen> blocks = new ArrayList<>();
        // Sparse rays sample only the front hemisphere and never load a chunk deliberately.
        if (includeBlocks) for (int yaw = -60; yaw <= 60; yaw += 20) for (int pitch = -30; pitch <= 30; pitch += 20) {
            Location ray = eye.clone();
            ray.setYaw(eye.getYaw() + yaw); ray.setPitch(Math.max(-89, Math.min(89, eye.getPitch() + pitch)));
            double loadedDistance = loadedDistance(eye, ray.getDirection(), radius);
            if (loadedDistance < .1) continue;
            RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, ray.getDirection(), loadedDistance, FluidCollisionMode.NEVER, true);
            if (hit == null || hit.getHitBlock() == null) continue;
            Block block = hit.getHitBlock(); Material type = block.getType();
            if (!(type.name().endsWith("_LOG") || type == Material.STONE || type == Material.CRAFTING_TABLE
                    || type.name().endsWith("_ORE") || type.name().endsWith("_BED"))) continue;
            BlockSeen item = new BlockSeen(type.name(), block.getX(), block.getY(), block.getZ(),
                    Math.round(eye.distance(block.getLocation().add(.5, .5, .5)) * 10.0) / 10.0,
                    direction(eye, hit.getHitPosition().clone().subtract(eye.toVector())));
            if (blocks.stream().noneMatch(b -> b.x() == item.x() && b.y() == item.y() && b.z() == item.z())) blocks.add(item);
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (var item : bot.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) continue;
            String name = item.getType().name();
            if (counts.containsKey(name) || counts.size() < 20) counts.merge(name, item.getAmount(), Integer::sum);
        }
        List<String> inventory = counts.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue()).toList();
        long time = bot.getWorld().getTime();
        String timeOfDay = time < 1000 || time >= 23000 ? "SUNRISE" : time < 11000 ? "DAY" : time < 13000 ? "SUNSET" : "NIGHT";
        var maxHealth = bot.getAttribute(Attribute.MAX_HEALTH);
        return new Snapshot(bot.getName(), bot.getHealth(), maxHealth == null ? 20 : maxHealth.getValue(), bot.getFoodLevel(), heldDescription(bot.getInventory().getItemInMainHand()),
                List.copyOf(inventory), bot.getLocation().getBlock().getBiome().toString(),
                timeOfDay, bot.getWorld().hasStorm(), task, List.copyOf(seen), List.copyOf(blocks));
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
        RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, direction, distance, FluidCollisionMode.NEVER, true);
        return hit == null || hit.getHitPosition().distanceSquared(eye.toVector()) >= distance * distance - .1;
    }
    static boolean visibleBlock(Location eye, Block block) {
        Location center = block.getLocation().add(.5, .5, .5);
        if (!eye.getWorld().equals(center.getWorld())) return false;
        Vector delta = center.toVector().subtract(eye.toVector());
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
