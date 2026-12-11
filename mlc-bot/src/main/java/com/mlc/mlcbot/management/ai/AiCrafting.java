package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.aiplayer.api.VirtualPlayerAdapter;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Arrays;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryType;

/** Bounded one-craft planner using the server's recipes and a real player's inventory. */
final class AiCrafting {
    private static final int SEARCH_BUDGET = 2048;
    private AiCrafting() { }

    static String craft(VirtualPlayerAdapter adapter, String requested, boolean craftingTable) {
        String outcome = craftExact(adapter, requested, craftingTable);
        if (("NO_CRAFT_RECIPE_OR_MATERIAL".equals(outcome) || "CRAFT_UNKNOWN_ITEM".equals(outcome))
                && ("PLANKS".equals(requested) || requested.endsWith("_PLANKS"))) {
            for (ItemStack item : adapter.player().getInventory().getStorageContents()) {
                if (item == null || item.getType().isAir()) continue;
                String name = item.getType().name();
                if (!name.endsWith("_LOG") && !name.endsWith("_WOOD")) continue;
                String candidate = name.replaceFirst("^STRIPPED_", "").replaceFirst("_(LOG|WOOD)$", "") + "_PLANKS";
                if (candidate.equals(requested)) continue;
                String retry = craftExact(adapter, candidate, craftingTable);
                if (retry.startsWith("CRAFTED_")) return retry;
            }
        }
        return outcome;
    }

    private static String craftExact(VirtualPlayerAdapter adapter, String requested, boolean craftingTable) {
        Player bot = adapter.player();
        Material resultType = Material.matchMaterial(requested);
        if (resultType == null || resultType.isAir() || !resultType.isItem()) return "CRAFT_UNKNOWN_ITEM";
        ItemStack[] contents = bot.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) if (contents[i] != null) contents[i] = contents[i].clone();
        int considered = 0;
        for (Recipe recipe : Bukkit.getRecipesFor(new ItemStack(resultType))) {
            if (++considered > 128) break;
            RecipeChoice[] choices = choices(recipe, craftingTable);
            if (choices == null) continue;
            Plan plan = new Plan(contents, choices);
            if (!plan.search(0)) continue;
            Recipe actual = Bukkit.getCraftingRecipe(plan.matrix, bot.getWorld());
            if (actual == null || actual.getResult().getType() != resultType) continue;
            ItemStack[] probe = new ItemStack[plan.matrix.length];
            for (int i = 0; i < probe.length; i++) if (plan.matrix[i] != null) probe[i] = plan.matrix[i].clone();
            var eventResult = Bukkit.craftItemResult(probe, bot.getWorld(), bot);
            ItemStack result = eventResult.getResult();
            if (result == null || result.getType() != resultType || result.getAmount() < 1
                    || result.getAmount() > actual.getResult().getAmount()) return "CRAFT_DENIED";
            List<ItemStack> outputs = new ArrayList<>();
            outputs.add(result.clone());
            for (ItemStack remaining : eventResult.getResultingMatrix()) {
                if (remaining != null && !remaining.getType().isAir() && remaining.getAmount() > 0) outputs.add(remaining.clone());
            }
            for (ItemStack remaining : eventResult.getOverflowItems()) {
                if (remaining != null && !remaining.getType().isAir() && remaining.getAmount() > 0) outputs.add(remaining.clone());
            }
            InventoryView view = adapter.craftingView();
            if (!(view.getTopInventory() instanceof CraftingInventory craftInventory)) return "CRAFT_VIEW_UNAVAILABLE";
            craftInventory.setMatrix(plan.matrix);
            craftInventory.setResult(result.clone());
            ItemStack cursorBefore = view.getCursor() == null ? null : view.getCursor().clone();
            CraftItemEvent craftEvent = new CraftItemEvent(actual, view, InventoryType.SlotType.RESULT, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            Bukkit.getPluginManager().callEvent(craftEvent);
            if (craftEvent.isCancelled()) return "CRAFT_DENIED";
            if (!java.util.Objects.equals(cursorBefore, view.getCursor()) || !result.equals(craftInventory.getResult())
                    || !sameMatrix(plan.matrix, craftInventory.getMatrix())) return "CRAFT_EVENT_CHANGED";
            ItemStack[] current = bot.getInventory().getStorageContents();
            for (int i = 0; i < current.length; i++) {
                if (plan.used[i] == 0) continue;
                if (current[i] == null || !current[i].isSimilar(contents[i]) || current[i].getAmount() < plan.used[i]) return "CRAFT_MATERIAL_CHANGED";
            }
            ItemStack[] next = applyCraft(current, plan.used, outputs);
            if (next == null) return "INVENTORY_FULL";
            if (!Arrays.equals(current, bot.getInventory().getStorageContents())) return "CRAFT_MATERIAL_CHANGED";
            bot.getInventory().setStorageContents(next);
            return "CRAFTED_" + result.getType().name();
        }
        return "NO_CRAFT_RECIPE_OR_MATERIAL";
    }

    private static RecipeChoice[] choices(Recipe recipe, boolean craftingTable) {
        int side = craftingTable ? 3 : 2;
        RecipeChoice[] result = new RecipeChoice[9];
        if (recipe instanceof ShapedRecipe shaped) {
            String[] rows = shaped.getShape();
            if (rows.length > side) return null;
            Map<Character, RecipeChoice> ingredients = shaped.getChoiceMap();
            boolean hasIngredient = false;
            for (int y = 0; y < rows.length; y++) {
                if (rows[y].length() > side) return null;
                for (int x = 0; x < rows[y].length(); x++) {
                    char symbol = rows[y].charAt(x);
                    if (symbol != ' ') {
                        RecipeChoice choice = ingredients.get(symbol);
                        if (choice != null && !choice.equals(RecipeChoice.empty())) {
                            result[y * 3 + x] = choice;
                            hasIngredient = true;
                        }
                    }
                }
            }
            return hasIngredient ? result : null;
        }
        if (recipe instanceof ShapelessRecipe shapeless) {
            List<RecipeChoice> ingredients = shapeless.getChoiceList();
            if (ingredients.isEmpty() || ingredients.size() > side * side) return null;
            for (int i = 0; i < ingredients.size(); i++) result[(i / side) * 3 + i % side] = ingredients.get(i);
            return result;
        }
        return null;
    }

    private static boolean sameMatrix(ItemStack[] expected, ItemStack[] actual) {
        if (actual.length != expected.length) return false;
        for (int i = 0; i < expected.length; i++) {
            boolean expectedEmpty = expected[i] == null || expected[i].getType().isAir();
            boolean actualEmpty = actual[i] == null || actual[i].getType().isAir();
            if (expectedEmpty != actualEmpty) return false;
            if (!expectedEmpty && !expected[i].equals(actual[i])) return false;
        }
        return true;
    }
    private static ItemStack[] applyCraft(ItemStack[] contents, int[] used, List<ItemStack> outputs) {
        ItemStack[] next = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == null || contents[i].getType().isAir()) continue;
            int remaining = contents[i].getAmount() - used[i];
            if (remaining > 0) { next[i] = contents[i].clone(); next[i].setAmount(remaining); }
        }
        for (ItemStack output : outputs) {
            int remaining = output.getAmount();
            for (ItemStack item : next) {
                if (item == null || !item.isSimilar(output)) continue;
                int moved = Math.min(remaining, Math.max(0, item.getMaxStackSize() - item.getAmount()));
                item.setAmount(item.getAmount() + moved); remaining -= moved;
                if (remaining == 0) break;
            }
            for (int i = 0; i < next.length && remaining > 0; i++) {
                if (next[i] != null) continue;
                int moved = Math.min(remaining, output.getMaxStackSize());
                next[i] = output.clone(); next[i].setAmount(moved); remaining -= moved;
            }
            if (remaining > 0) return null;
        }
        return next;
    }

    private static final class Plan {
        final ItemStack[] inventory;
        final RecipeChoice[] choices;
        final ItemStack[] matrix = new ItemStack[9];
        final int[] used;
        int remaining = SEARCH_BUDGET;
        Plan(ItemStack[] inventory, RecipeChoice[] choices) {
            this.inventory = inventory; this.choices = choices; this.used = new int[inventory.length];
        }
        boolean search(int index) {
            if (--remaining < 0) return false;
            if (index == choices.length) return true;
            if (choices[index] == null) return search(index + 1);
            for (int slot = 0; slot < inventory.length; slot++) {
                ItemStack item = inventory[slot];
                if (item == null || item.getType().isAir() || used[slot] >= item.getAmount() || !choices[index].test(item)) continue;
                used[slot]++; matrix[index] = item.clone(); matrix[index].setAmount(1);
                if (search(index + 1)) return true;
                used[slot]--; matrix[index] = null;
            }
            return false;
        }
    }
}
