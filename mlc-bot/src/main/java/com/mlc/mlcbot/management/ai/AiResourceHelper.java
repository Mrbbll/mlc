package com.mlc.mlcbot.management.ai;

import com.google.gson.JsonObject;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Shared resource matching, inventory counting, world resource search,
 * prompt scratchpad assembly, and actionable-instruction detection for AI goals.
 */
final class AiResourceHelper {

    private static final Pattern ACTIONABLE_PATTERN = Pattern.compile(
            "(挖|砍|采|撸|做|合成|制作|打造|造|打|杀|砍死|干掉|攻击|跟着|跟随|过来|走|拿|给|丢|送|睡|熔|烧|存|取|穿|装备|建造|庇护所"
                    + "|\\b(mine|chop|gather|collect|craft|make|build|kill|attack|fight|follow|come|give|drop|smelt|cook|sleep|equip|store|deposit|withdraw)\\b)",
            Pattern.CASE_INSENSITIVE);

    private AiResourceHelper() {}

    static String normalizeResourceKey(String raw) {
        if (raw == null || raw.isBlank()) return "LOG";
        String key = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (key.startsWith("MINECRAFT:")) key = key.substring("MINECRAFT:".length());
        if (key.equals("WOOD") || key.equals("LOGS") || key.equals("TREE") || key.endsWith("_LOG") || key.endsWith("_STEM")) {
            return "LOG";
        }
        return switch (key) {
            case "STONE", "COBBLESTONE", "COBBLE", "DEEPSLATE" -> "STONE";
            case "COAL", "COAL_ORE", "DEEPSLATE_COAL_ORE" -> "COAL_ORE";
            case "IRON", "RAW_IRON", "IRON_ORE", "DEEPSLATE_IRON_ORE" -> "IRON_ORE";
            case "GOLD", "RAW_GOLD", "GOLD_ORE", "DEEPSLATE_GOLD_ORE" -> "GOLD_ORE";
            case "COPPER", "RAW_COPPER", "COPPER_ORE", "DEEPSLATE_COPPER_ORE" -> "COPPER_ORE";
            case "DIAMOND", "DIAMOND_ORE", "DEEPSLATE_DIAMOND_ORE" -> "DIAMOND_ORE";
            case "REDSTONE", "REDSTONE_ORE", "DEEPSLATE_REDSTONE_ORE" -> "REDSTONE_ORE";
            case "LAPIS", "LAPIS_LAZULI", "LAPIS_ORE", "DEEPSLATE_LAPIS_ORE" -> "LAPIS_ORE";
            case "EMERALD", "EMERALD_ORE", "DEEPSLATE_EMERALD_ORE" -> "EMERALD_ORE";
            case "SAND" -> "SAND";
            case "DIRT", "GRASS", "GRASS_BLOCK" -> "DIRT";
            case "CLAY", "CLAY_BALL" -> "CLAY";
            case "GRAVEL", "FLINT" -> "GRAVEL";
            default -> key;
        };
    }

    static boolean matchesBlock(Material type, String resourceKey) {
        if (type == null || type.isAir()) return false;
        String key = normalizeResourceKey(resourceKey);
        return switch (key) {
            case "LOG" -> Tag.LOGS.isTagged(type) || type.name().endsWith("_LOG") || type.name().endsWith("_STEM");
            case "STONE" -> type == Material.STONE || type == Material.COBBLESTONE || type == Material.DEEPSLATE;
            case "COAL_ORE" -> type == Material.COAL_ORE || type == Material.DEEPSLATE_COAL_ORE;
            case "IRON_ORE" -> type == Material.IRON_ORE || type == Material.DEEPSLATE_IRON_ORE;
            case "GOLD_ORE" -> type == Material.GOLD_ORE || type == Material.DEEPSLATE_GOLD_ORE;
            case "COPPER_ORE" -> type == Material.COPPER_ORE || type == Material.DEEPSLATE_COPPER_ORE;
            case "DIAMOND_ORE" -> type == Material.DIAMOND_ORE || type == Material.DEEPSLATE_DIAMOND_ORE;
            case "REDSTONE_ORE" -> type == Material.REDSTONE_ORE || type == Material.DEEPSLATE_REDSTONE_ORE;
            case "LAPIS_ORE" -> type == Material.LAPIS_ORE || type == Material.DEEPSLATE_LAPIS_ORE;
            case "EMERALD_ORE" -> type == Material.EMERALD_ORE || type == Material.DEEPSLATE_EMERALD_ORE;
            case "DIRT" -> type == Material.DIRT || type == Material.GRASS_BLOCK;
            default -> type.name().equalsIgnoreCase(key);
        };
    }

    static int countResourceInInventory(Player bot, String resourceKey) {
        String key = normalizeResourceKey(resourceKey);
        int sum = 0;
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) continue;
            Material t = item.getType();
            boolean match = switch (key) {
                case "LOG" -> Tag.LOGS.isTagged(t) || t.name().endsWith("_LOG") || t.name().endsWith("_STEM");
                case "STONE" -> t == Material.COBBLESTONE || t == Material.STONE || t == Material.COBBLED_DEEPSLATE;
                case "COAL_ORE" -> t == Material.COAL || t == Material.COAL_ORE || t == Material.DEEPSLATE_COAL_ORE;
                case "IRON_ORE" -> t == Material.RAW_IRON || t == Material.IRON_ORE || t == Material.DEEPSLATE_IRON_ORE;
                case "GOLD_ORE" -> t == Material.RAW_GOLD || t == Material.GOLD_ORE || t == Material.DEEPSLATE_GOLD_ORE;
                case "COPPER_ORE" -> t == Material.RAW_COPPER || t == Material.COPPER_ORE || t == Material.DEEPSLATE_COPPER_ORE;
                case "DIAMOND_ORE" -> t == Material.DIAMOND || t == Material.DIAMOND_ORE || t == Material.DEEPSLATE_DIAMOND_ORE;
                case "REDSTONE_ORE" -> t == Material.REDSTONE;
                case "LAPIS_ORE" -> t == Material.LAPIS_LAZULI;
                case "EMERALD_ORE" -> t == Material.EMERALD;
                case "CLAY" -> t == Material.CLAY_BALL || t == Material.CLAY;
                case "GRAVEL" -> t == Material.GRAVEL || t == Material.FLINT;
                case "DIRT" -> t == Material.DIRT || t == Material.GRASS_BLOCK;
                default -> t.name().equalsIgnoreCase(key);
            };
            if (match) sum += item.getAmount();
        }
        return sum;
    }

    static int countMaterialInInventory(Player bot, Material target) {
        if (target == null) return 0;
        int sum = 0;
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (item != null && item.getType() == target) sum += item.getAmount();
        }
        return sum;
    }

    static Optional<AiPerception.BlockSeen> findResourceBlock(
            Player bot,
            String resourceKey,
            List<AiPerception.BlockSeen> seenBlocks,
            Map<String, Long> unavailableResources,
            long now) {
        String key = normalizeResourceKey(resourceKey);
        if (seenBlocks != null && !seenBlocks.isEmpty()) {
            Optional<AiPerception.BlockSeen> visibleFirst = seenBlocks.stream()
                    .filter(b -> {
                        Material mat = Material.matchMaterial(b.material());
                        return mat != null && matchesBlock(mat, key);
                    })
                    .filter(b -> unavailableResources.getOrDefault(
                            AiBody.resourceKey(bot.getWorld().getUID(), b.x(), b.y(), b.z()), 0L) <= now)
                    .filter(b -> bot.getWorld().isChunkLoaded(b.x() >> 4, b.z() >> 4)
                            && AiInventoryCapacity.canGather(bot, bot.getWorld().getBlockAt(b.x(), b.y(), b.z())))
                    .sorted(Comparator.comparing((AiPerception.BlockSeen b) -> !b.visible())
                            .thenComparingDouble(AiPerception.BlockSeen::distance))
                    .findFirst();
            if (visibleFirst.isPresent()) return visibleFirst;
        }
        Location origin = bot.getLocation();
        var world = origin.getWorld();
        int cx = origin.getBlockX(), cy = origin.getBlockY(), cz = origin.getBlockZ();
        AiPerception.BlockSeen best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -18; dx <= 18; dx++) {
            for (int dy = -6; dy <= 10; dy++) {
                for (int dz = -18; dz <= 18; dz++) {
                    int x = cx + dx, y = cy + dy, z = cz + dz;
                    if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    Block block = world.getBlockAt(x, y, z);
                    if (!matchesBlock(block.getType(), key)) continue;
                    String rKey = AiBody.resourceKey(world.getUID(), x, y, z);
                    if (unavailableResources.getOrDefault(rKey, 0L) > now) continue;
                    if (!AiInventoryCapacity.canGather(bot, block)) continue;
                    double distSq = dx * dx + dy * dy + dz * dz;
                    if (distSq < bestScore) {
                        bestScore = distSq;
                        best = new AiPerception.BlockSeen(
                                block.getType().name(),
                                x,
                                y,
                                z,
                                Math.round(Math.sqrt(distSq) * 10.0) / 10.0,
                                "nearby",
                                AiPerception.visibleBlockAnyFace(bot.getEyeLocation(), block));
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    static boolean looksActionableInstruction(String text) {
        if (text == null || text.isBlank()) return false;
        return ACTIONABLE_PATTERN.matcher(text).find();
    }

    static JsonObject buildScratchpad(
            String goalDesc,
            String progressText,
            String lastBlocker,
            String memorySummary,
            boolean autoEat,
            boolean collectDrops,
            boolean selfDefense,
            boolean stay) {
        JsonObject plan = new JsonObject();
        if (goalDesc != null && !goalDesc.isBlank()) plan.addProperty("current_goal", goalDesc);
        if (progressText != null && !progressText.isBlank()) plan.addProperty("progress", progressText);
        if (lastBlocker != null && !lastBlocker.isBlank()) plan.addProperty("last_blocker", lastBlocker);
        if (memorySummary != null && !memorySummary.isBlank()) plan.addProperty("long_term_summary", memorySummary);
        JsonObject modes = new JsonObject();
        modes.addProperty("auto_eat", autoEat);
        modes.addProperty("collect_drops", collectDrops);
        modes.addProperty("self_defense", selfDefense);
        modes.addProperty("stay", stay);
        plan.add("modes", modes);
        return plan;
    }
}
