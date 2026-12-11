package com.mlc.mlcbot.management.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;

/**
 * Recursive crafting & smelting dependency planner inspired by Mindcraft's recipe solver.
 * Inspects live Bukkit recipes against the bot's inventory and returns the next concrete step
 * (gather raw block, smelt, craft 2x2, place crafting table, or craft 3x3).
 */
final class AiDependencyPlanner {

    private static final int MAX_DEPTH = 8;

    enum ActionKind {
        ALREADY_HAVE,
        CRAFT_INVENTORY,
        CRAFT_AT_TABLE,
        PLACE_CRAFTING_TABLE,
        GATHER_RESOURCE,
        SMELT_RESOURCE,
        UNRESOLVABLE
    }

    /** Concrete next action plus optional resource/fuel detail. */
    record Step(
            ActionKind kind,
            Material target,
            String resourceKey,
            Material auxiliary,
            int count,
            String reason) {}

    private AiDependencyPlanner() {}

    static Step nextStep(
            PlayerInventory inventory,
            Material target,
            int neededCount,
            boolean hasTableNearby,
            boolean hasFurnaceNearby) {
        if (target == null || target.isAir() || neededCount <= 0) {
            return new Step(ActionKind.UNRESOLVABLE, target, "", null, 0, "INVALID_TARGET");
        }
        Map<Material, Integer> inv = snapshotInventory(inventory);
        Set<Material> visiting = new HashSet<>();
        return resolve(target, neededCount, inv, hasTableNearby, hasFurnaceNearby, visiting, 0);
    }

    static Material matchMaterialOrAlias(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String key = raw.trim().toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        if (key.startsWith("MINECRAFT:")) key = key.substring("MINECRAFT:".length());
        return switch (key) {
            case "WOOD", "LOG", "LOGS" -> Material.OAK_LOG;
            case "PLANK", "PLANKS" -> Material.OAK_PLANKS;
            case "STONE", "COBBLE", "COBBLE_STONE" -> Material.COBBLESTONE;
            case "TABLE", "WORKBENCH" -> Material.CRAFTING_TABLE;
            case "BED" -> Material.WHITE_BED;
            case "IRON" -> Material.IRON_INGOT;
            case "GOLD" -> Material.GOLD_INGOT;
            default -> Material.matchMaterial(key);
        };
    }

    static String gatherKeyFor(Material material) {
        if (material == null) return null;
        String name = material.name();
        if (Tag.LOGS.isTagged(material) || name.endsWith("_LOG") || name.endsWith("_WOOD") || name.endsWith("_STEM")) {
            return "LOG";
        }
        return switch (material) {
            case COBBLESTONE, COBBLED_DEEPSLATE, STONE -> "STONE";
            case COAL, COAL_ORE, DEEPSLATE_COAL_ORE -> "COAL_ORE";
            case RAW_IRON, IRON_ORE, DEEPSLATE_IRON_ORE -> "IRON_ORE";
            case RAW_GOLD, GOLD_ORE, DEEPSLATE_GOLD_ORE -> "GOLD_ORE";
            case RAW_COPPER, COPPER_ORE, DEEPSLATE_COPPER_ORE -> "COPPER_ORE";
            case DIAMOND, DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE -> "DIAMOND_ORE";
            case REDSTONE, REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE -> "REDSTONE_ORE";
            case LAPIS_LAZULI, LAPIS_ORE, DEEPSLATE_LAPIS_ORE -> "LAPIS_ORE";
            case EMERALD, EMERALD_ORE, DEEPSLATE_EMERALD_ORE -> "EMERALD_ORE";
            case SAND, GLASS -> "SAND";
            case DIRT, GRASS_BLOCK -> "DIRT";
            case CLAY_BALL, CLAY -> "CLAY";
            case GRAVEL, FLINT -> "GRAVEL";
            default -> material.isBlock() ? name : null;
        };
    }

    static Map<Material, Integer> snapshotInventory(PlayerInventory inventory) {
        Map<Material, Integer> counts = new EnumMap<>(Material.class);
        if (inventory == null) return counts;
        for (ItemStack item : inventory.getStorageContents()) {
            if (item == null || item.getType().isAir() || item.getAmount() <= 0) continue;
            counts.merge(item.getType(), item.getAmount(), Integer::sum);
        }
        return counts;
    }

    private static Step resolve(
            Material target,
            int count,
            Map<Material, Integer> inv,
            boolean hasTableNearby,
            boolean hasFurnaceNearby,
            Set<Material> visiting,
            int depth) {
        if (depth > MAX_DEPTH || visiting.contains(target)) {
            String raw = gatherKeyFor(target);
            if (raw != null) {
                return new Step(ActionKind.GATHER_RESOURCE, target, raw, null, count, "gather " + raw);
            }
            return new Step(ActionKind.UNRESOLVABLE, target, "", null, count, "CYCLE_OR_DEPTH_LIMIT");
        }
        visiting.add(target);
        try {
            // Check crafting recipes first (unless it's a pure raw ore/log better gathered directly).
            if (!isStrictlyGatherFirst(target)) {
                Step craftStep = tryCraftingRecipes(target, count, inv, hasTableNearby, hasFurnaceNearby, visiting, depth);
                if (craftStep != null) return craftStep;

                Step smeltStep = trySmeltingRecipe(target, count, inv, hasTableNearby, hasFurnaceNearby, visiting, depth);
                if (smeltStep != null) return smeltStep;
            }

            String gatherKey = gatherKeyFor(target);
            if (gatherKey != null) {
                return new Step(ActionKind.GATHER_RESOURCE, target, gatherKey, null, Math.max(1, count),
                        "need raw " + gatherKey);
            }
            return new Step(ActionKind.UNRESOLVABLE, target, "", null, count, "NO_RECIPE_FOR_" + target.name());
        } finally {
            visiting.remove(target);
        }
    }

    private static boolean isStrictlyGatherFirst(Material m) {
        return Tag.LOGS.isTagged(m)
                || m == Material.COBBLESTONE
                || m == Material.RAW_IRON
                || m == Material.RAW_GOLD
                || m == Material.RAW_COPPER
                || m == Material.COAL
                || m == Material.DIAMOND
                || m == Material.SAND
                || m == Material.DIRT;
    }

    private static Step tryCraftingRecipes(
            Material target,
            int neededCount,
            Map<Material, Integer> inv,
            boolean hasTableNearby,
            boolean hasFurnaceNearby,
            Set<Material> visiting,
            int depth) {
        List<CraftingCandidate> candidates = findCraftingCandidates(target, inv);
        if (candidates.isEmpty()) return null;

        // If any recipe has all ingredients currently in inventory, use it right now!
        for (CraftingCandidate candidate : candidates) {
            if (hasAllIngredients(candidate, inv)) {
                if (candidate.requiresTable() && !hasTableNearby) {
                    if (inv.getOrDefault(Material.CRAFTING_TABLE, 0) > 0) {
                        return new Step(ActionKind.PLACE_CRAFTING_TABLE, Material.CRAFTING_TABLE, "", null, 1,
                                "place crafting table for " + target.name());
                    }
                    Step tableStep = resolve(Material.CRAFTING_TABLE, 1, inv, false, hasFurnaceNearby, visiting, depth + 1);
                    if (tableStep.kind() != ActionKind.UNRESOLVABLE) return tableStep;
                }
                return new Step(
                        candidate.requiresTable() ? ActionKind.CRAFT_AT_TABLE : ActionKind.CRAFT_INVENTORY,
                        candidate.actualOutput(),
                        "",
                        null,
                        neededCount,
                        "craft " + candidate.actualOutput().name());
            }
        }

        // Otherwise inspect best recipe and resolve its first missing prerequisite.
        CraftingCandidate best = candidates.get(0);
        int batches = Math.max(1, (neededCount + best.outputAmount() - 1) / best.outputAmount());
        for (Requirement req : best.requirements()) {
            int have = countAvailable(req.choice(), inv);
            int totalNeeded = req.amount() * batches;
            if (have >= totalNeeded) continue;
            int deficit = totalNeeded - have;
            Material chosen = pickPreferredIngredient(req.choice(), inv);
            if (chosen == null) continue;
            Step sub = resolve(chosen, deficit, inv, hasTableNearby, hasFurnaceNearby, visiting, depth + 1);
            if (sub.kind() != ActionKind.UNRESOLVABLE) return sub;
        }
        return null;
    }

    private static Step trySmeltingRecipe(
            Material target,
            int neededCount,
            Map<Material, Integer> inv,
            boolean hasTableNearby,
            boolean hasFurnaceNearby,
            Set<Material> visiting,
            int depth) {
        FurnaceRecipe matched = findFurnaceRecipe(target, inv);
        if (matched == null) return null;

        RecipeChoice inputChoice = matched.getInputChoice();
        Material inputMaterial = pickPreferredIngredient(inputChoice, inv);
        if (inputMaterial == null) return null;

        int haveInput = countAvailable(inputChoice, inv);
        if (haveInput < neededCount) {
            return resolve(inputMaterial, neededCount - haveInput, inv, hasTableNearby, hasFurnaceNearby, visiting, depth + 1);
        }

        if (!hasFurnaceNearby && inv.getOrDefault(Material.FURNACE, 0) <= 0) {
            Step furnaceStep = resolve(Material.FURNACE, 1, inv, hasTableNearby, false, visiting, depth + 1);
            if (furnaceStep.kind() != ActionKind.UNRESOLVABLE) return furnaceStep;
        }

        Material fuel = pickAvailableFuel(inv);
        if (fuel == null) {
            // Need fuel (prefer coal or planks/logs).
            if (inv.getOrDefault(Material.COAL, 0) <= 0 && inv.getOrDefault(Material.CHARCOAL, 0) <= 0) {
                return new Step(ActionKind.GATHER_RESOURCE, Material.COAL, "COAL_ORE", null, 1, "need fuel for smelting");
            }
            fuel = Material.COAL;
        }
        return new Step(ActionKind.SMELT_RESOURCE, target, "", fuel, neededCount,
                "smelt " + inputMaterial.name() + " into " + target.name());
    }

    static Material findAvailableSmeltInput(PlayerInventory inv, Material output) {
        if (inv == null || output == null) return null;
        Map<Material, Integer> counts = snapshotInventory(inv);
        FurnaceRecipe match = findFurnaceRecipe(output, counts);
        return match != null ? pickPreferredIngredient(match.getInputChoice(), counts) : null;
    }

    private static FurnaceRecipe findFurnaceRecipe(Material target, Map<Material, Integer> inv) {
        FurnaceRecipe fallback = null;
        Iterator<Recipe> it = Bukkit.recipeIterator();
        while (it.hasNext()) {
            Recipe recipe = it.next();
            if (!(recipe instanceof FurnaceRecipe furnace)) continue;
            if (furnace.getResult().getType() != target) continue;
            if (countAvailable(furnace.getInputChoice(), inv) > 0) return furnace;
            if (fallback == null) fallback = furnace;
        }
        return fallback;
    }

    private static Material pickAvailableFuel(Map<Material, Integer> inv) {
        if (inv.getOrDefault(Material.COAL, 0) > 0) return Material.COAL;
        if (inv.getOrDefault(Material.CHARCOAL, 0) > 0) return Material.CHARCOAL;
        for (Map.Entry<Material, Integer> entry : inv.entrySet()) {
            if (entry.getValue() <= 0) continue;
            Material m = entry.getKey();
            if (Tag.PLANKS.isTagged(m) || Tag.LOGS.isTagged(m)) return m;
        }
        return null;
    }

    private record Requirement(RecipeChoice choice, int amount) {}

    private record CraftingCandidate(
            Material actualOutput,
            int outputAmount,
            boolean requiresTable,
            List<Requirement> requirements,
            int score) {}

    private static List<CraftingCandidate> findCraftingCandidates(Material target, Map<Material, Integer> inv) {
        List<CraftingCandidate> candidates = new ArrayList<>();
        collectCandidatesFor(target, inv, candidates);

        // Support any plank color if generic planks requested or oak requested without oak logs.
        if (Tag.PLANKS.isTagged(target)) {
            for (Material m : Tag.LOGS.getValues()) {
                if (inv.getOrDefault(m, 0) <= 0) continue;
                String prefix = m.name().replaceFirst("^STRIPPED_", "").replaceFirst("_(LOG|WOOD|STEM)$", "");
                Material matchingPlank = Material.matchMaterial(prefix + "_PLANKS");
                if (matchingPlank != null && matchingPlank != target) {
                    collectCandidatesFor(matchingPlank, inv, candidates);
                }
            }
        }

        candidates.sort(Comparator.comparingInt(CraftingCandidate::score).reversed());
        return candidates;
    }

    private static void collectCandidatesFor(
            Material output,
            Map<Material, Integer> inv,
            List<CraftingCandidate> out) {
        for (Recipe recipe : Bukkit.getRecipesFor(new ItemStack(output))) {
            List<RecipeChoice> rawChoices = extractRawChoices(recipe);
            if (rawChoices == null || rawChoices.isEmpty()) continue;

            boolean requiresTable = requiresCraftingTable(recipe, rawChoices.size());
            List<Requirement> aggregated = aggregateChoices(rawChoices);
            if (aggregated.isEmpty()) continue;

            // Skip decompacting recipes (e.g. IRON_BLOCK -> 9 IRON_INGOT) unless compressed block is in inventory.
            if (isDecompactingWithoutStock(output, aggregated, inv)) continue;

            int score = scoreCandidate(output, aggregated, inv, requiresTable);
            out.add(new CraftingCandidate(
                    output,
                    Math.max(1, recipe.getResult().getAmount()),
                    requiresTable,
                    aggregated,
                    score));
        }
    }

    private static boolean isDecompactingWithoutStock(
            Material output,
            List<Requirement> requirements,
            Map<Material, Integer> inv) {
        if (requirements.size() != 1 || requirements.get(0).amount() != 1) return false;
        Material single = pickFirstMaterial(requirements.get(0).choice());
        if (single == null) return false;
        String name = single.name();
        if ((name.endsWith("_BLOCK") || name.equals("RAW_IRON_BLOCK") || name.equals("RAW_GOLD_BLOCK")
                || name.equals("RAW_COPPER_BLOCK"))
                && !Tag.PLANKS.isTagged(output)
                && inv.getOrDefault(single, 0) <= 0) {
            return true;
        }
        return false;
    }

    private static int scoreCandidate(
            Material output,
            List<Requirement> reqs,
            Map<Material, Integer> inv,
            boolean requiresTable) {
        int score = 0;
        if (hasChoicesPresent(reqs, inv)) score += 1000;
        for (Requirement r : reqs) {
            if (countAvailable(r.choice(), inv) >= r.amount()) score += 200;
            else if (countAvailable(r.choice(), inv) > 0) score += 50;
            Material sample = pickFirstMaterial(r.choice());
            if (sample != null) {
                if (Tag.LOGS.isTagged(sample) && !sample.name().startsWith("STRIPPED_") && sample.name().endsWith("_LOG")) {
                    score += 80;
                }
                if (sample == Material.IRON_NUGGET || sample == Material.GOLD_NUGGET) {
                    score -= 300;
                }
            }
        }
        if (!requiresTable) score += 20;
        if (output == Material.OAK_PLANKS && countAnyLog(inv) == 0) score += 10;
        return score;
    }

    private static boolean hasChoicesPresent(List<Requirement> reqs, Map<Material, Integer> inv) {
        for (Requirement req : reqs) {
            if (countAvailable(req.choice(), inv) < req.amount()) return false;
        }
        return true;
    }

    private static boolean hasAllIngredients(CraftingCandidate candidate, Map<Material, Integer> inv) {
        return hasChoicesPresent(candidate.requirements(), inv);
    }

    private static List<RecipeChoice> extractRawChoices(Recipe recipe) {
        if (recipe instanceof ShapelessRecipe shapeless) {
            return shapeless.getChoiceList();
        }
        if (recipe instanceof ShapedRecipe shaped) {
            Map<Character, RecipeChoice> map = shaped.getChoiceMap();
            List<RecipeChoice> list = new ArrayList<>();
            for (String row : shaped.getShape()) {
                for (int i = 0; i < row.length(); i++) {
                    RecipeChoice c = map.get(row.charAt(i));
                    if (c != null && !c.equals(RecipeChoice.empty())) list.add(c);
                }
            }
            return list;
        }
        return null;
    }

    private static boolean requiresCraftingTable(Recipe recipe, int totalSlots) {
        if (recipe instanceof ShapelessRecipe) return totalSlots > 4;
        if (recipe instanceof ShapedRecipe shaped) {
            String[] shape = shaped.getShape();
            if (shape.length > 2) return true;
            for (String row : shape) {
                if (row.length() > 2) return true;
            }
            return false;
        }
        return true;
    }

    private static List<Requirement> aggregateChoices(List<RecipeChoice> choices) {
        List<Requirement> result = new ArrayList<>();
        for (RecipeChoice c : choices) {
            if (c == null) continue;
            boolean merged = false;
            for (int i = 0; i < result.size(); i++) {
                if (sameChoice(result.get(i).choice(), c)) {
                    result.set(i, new Requirement(result.get(i).choice(), result.get(i).amount() + 1));
                    merged = true;
                    break;
                }
            }
            if (!merged) result.add(new Requirement(c, 1));
        }
        return result;
    }

    private static boolean sameChoice(RecipeChoice a, RecipeChoice b) {
        if (a.equals(b)) return true;
        if (a instanceof RecipeChoice.MaterialChoice ma && b instanceof RecipeChoice.MaterialChoice mb) {
            return ma.getChoices().equals(mb.getChoices());
        }
        return false;
    }

    private static int countAvailable(RecipeChoice choice, Map<Material, Integer> inv) {
        if (choice instanceof RecipeChoice.MaterialChoice mc) {
            int sum = 0;
            for (Material m : Set.copyOf(mc.getChoices())) {
                sum += inv.getOrDefault(m, 0);
            }
            return sum;
        }
        if (choice instanceof RecipeChoice.ExactChoice ec) {
            Set<Material> seen = new HashSet<>();
            int sum = 0;
            for (ItemStack stack : ec.getChoices()) {
                if (stack != null && seen.add(stack.getType())) {
                    sum += inv.getOrDefault(stack.getType(), 0);
                }
            }
            return sum;
        }
        return 0;
    }

    private static Material pickPreferredIngredient(RecipeChoice choice, Map<Material, Integer> inv) {
        List<Material> options = allMaterials(choice);
        if (options.isEmpty()) return null;

        // 1. Prefer an option already in inventory.
        Material bestInInv = null;
        int bestCount = 0;
        for (Material m : options) {
            int have = inv.getOrDefault(m, 0);
            if (have > bestCount) {
                bestCount = have;
                bestInInv = m;
            }
        }
        if (bestInInv != null) return bestInInv;

        // 2. If picking planks, prefer the plank type matching a log already in inventory.
        for (Material m : options) {
            if (!Tag.PLANKS.isTagged(m)) continue;
            String prefix = m.name().replaceFirst("_PLANKS$", "");
            Material log = Material.matchMaterial(prefix + "_LOG");
            if (log != null && inv.getOrDefault(log, 0) > 0) return m;
        }

        // 3. Common sensible defaults over exotic variants (e.g. Blackstone or Bamboo).
        for (Material preferred : List.of(Material.COBBLESTONE, Material.OAK_PLANKS, Material.OAK_LOG, Material.COAL)) {
            if (options.contains(preferred)) return preferred;
        }
        return options.get(0);
    }

    private static Material pickFirstMaterial(RecipeChoice choice) {
        List<Material> options = allMaterials(choice);
        return options.isEmpty() ? null : options.get(0);
    }

    private static List<Material> allMaterials(RecipeChoice choice) {
        if (choice instanceof RecipeChoice.MaterialChoice mc) return mc.getChoices();
        if (choice instanceof RecipeChoice.ExactChoice ec) {
            List<Material> list = new ArrayList<>();
            for (ItemStack item : ec.getChoices()) {
                if (item != null && !item.getType().isAir()) list.add(item.getType());
            }
            return list;
        }
        return List.of();
    }

    private static int countAnyLog(Map<Material, Integer> inv) {
        int sum = 0;
        for (Map.Entry<Material, Integer> entry : inv.entrySet()) {
            if (Tag.LOGS.isTagged(entry.getKey())) sum += entry.getValue();
        }
        return sum;
    }
}
