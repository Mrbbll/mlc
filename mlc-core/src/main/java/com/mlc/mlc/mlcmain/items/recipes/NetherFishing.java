package com.mlc.mlc.mlcmain.items.recipes;

import com.mlc.mlc.mlcmain.fish.FishBait;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmithingTransformRecipe;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems.netheriteFishingRod;

/** 注册下界合金钓竿与耐高温鱼饵配方。 */
public final class NetherFishing {

    private NetherFishing() {
    }

    public static void registerRecipes() {
        SmithingTransformRecipe rodRecipe = new SmithingTransformRecipe(
                new NamespacedKey(instance, "netherite_fishing_rod"),
                new ItemStack(netheriteFishingRod),
                new RecipeChoice.MaterialChoice(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                new RecipeChoice.MaterialChoice(Material.FISHING_ROD),
                new RecipeChoice.MaterialChoice(Material.NETHERITE_INGOT)
        );
        Bukkit.addRecipe(rodRecipe);

        ShapelessRecipe baitRecipe = new ShapelessRecipe(
                new NamespacedKey(instance, "heatproof_bait"),
                FishBait.HEATPROOF.createItem(4)
        );
        baitRecipe.addIngredient(1, Material.MAGMA_CREAM);
        baitRecipe.addIngredient(1, Material.BLAZE_POWDER);
        baitRecipe.addIngredient(1, Material.NETHER_WART);
        Bukkit.addRecipe(baitRecipe);
    }
}
