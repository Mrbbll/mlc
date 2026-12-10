package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.aiplayer.api.VirtualPlayerAdapter;
import java.util.List;
import java.util.Map;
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
            var eventResult = Bukkit.craftItemResult(plan.matrix, bot.getWorld(), bot);
            ItemStack result = eventResult.getResult();
            if (result == null || result.getType() != resultType || result.getAmount() < 1
                    || result.getAmount() > actual.getResult().getAmount()) return "CRAFT_DENIED";
            // This planner only accepts recipes without a container remainder. The event can
            // mutate the matrix, so reject any unexpected output instead of duplicating items.
            for (ItemStack remaining : eventResult.getResultingMatrix()) {
                if (remaining != null && !remaining.getType().isAir() && remaining.getAmount() > 0) return "CRAFT_UNEXPECTED_REMAINDER";
            }
            if (!eventResult.getOverflowItems().isEmpty()) return "CRAFT_UNEXPECTED_REMAINDER";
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
            if (!hasSpace(current, plan.used, result)) return "INVENTORY_FULL";
            for (int i = 0; i < current.length; i++) {
                if (plan.used[i] == 0) continue;
                int left = current[i].getAmount() - plan.used[i];
                if (left == 0) bot.getInventory().setItem(i, null);
                else { current[i].setAmount(left); bot.getInventory().setItem(i, current[i]); }
            }
            for (ItemStack overflow : bot.getInventory().addItem(result).values()) {
                bot.getWorld().dropItemNaturally(bot.getLocation(), overflow);
            }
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
            for (int y = 0; y < rows.length; y++) {
                if (rows[y].length() > side) return null;
                for (int x = 0; x < rows[y].length(); x++) {
                    char symbol = rows[y].charAt(x);
                    if (symbol != ' ') {
                        RecipeChoice choice = ingredients.get(symbol);
                        if (choice == null) return null;
                        result[y * 3 + x] = choice;
                    }
                }
            }
            return result;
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
    private static boolean hasSpace(ItemStack[] contents, int[] used, ItemStack output) {
        int required = output.getAmount();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            int remaining = item == null ? 0 : item.getAmount() - used[i];
            if (remaining <= 0) required -= output.getMaxStackSize();
            else if (item.isSimilar(output)) required -= Math.max(0, item.getMaxStackSize() - remaining);
            if (required <= 0) return true;
        }
        return false;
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
