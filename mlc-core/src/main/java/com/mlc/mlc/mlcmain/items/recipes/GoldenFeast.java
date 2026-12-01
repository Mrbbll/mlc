package com.mlc.mlc.mlcmain.items.recipes;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ShapelessRecipe;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems.goldenFeast;

public final class GoldenFeast {

    private GoldenFeast() {
    }

    public static void goldenFeastRecipe() {
        ShapelessRecipe shapelessRecipe = new ShapelessRecipe(
                new NamespacedKey(instance, "golden_feast_recipe"),
                goldenFeast
        );
        shapelessRecipe.addIngredient(1, Material.GOLDEN_CARROT);
        shapelessRecipe.addIngredient(1, Material.GLISTERING_MELON_SLICE);
        shapelessRecipe.addIngredient(1, Material.GOLDEN_APPLE);
        Bukkit.addRecipe(shapelessRecipe);
    }
}
