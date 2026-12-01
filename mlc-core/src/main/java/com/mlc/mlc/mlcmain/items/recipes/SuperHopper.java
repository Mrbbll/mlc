package com.mlc.mlc.mlcmain.items.recipes;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ShapedRecipe;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems.superHopper;

public final class SuperHopper {
    private SuperHopper() {
    }

    public static void superHopperRecipe() {
        ShapedRecipe shapedRecipe = new ShapedRecipe(new NamespacedKey(instance, "super_hopper_recipe"), superHopper);
        shapedRecipe.shape("iei", "ihi", "iri");
        shapedRecipe.setIngredient('i', Material.IRON_INGOT)
                .setIngredient('e', Material.ENDER_EYE)
                .setIngredient('h', Material.HOPPER)
                .setIngredient('r', Material.REDSTONE_BLOCK);
//        Bukkit.addRecipe(shapedRecipe);
    }
}
