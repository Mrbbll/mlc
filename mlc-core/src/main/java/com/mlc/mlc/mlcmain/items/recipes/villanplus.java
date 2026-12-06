package com.mlc.mlc.mlcmain.items.recipes;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;

import static com.mlc.mlc.Mlc.instance;

public class villanplus {
    public static void register() {
        // 注册配方
        // 附魔之瓶用青晶石合成，无序配方
        ShapelessRecipe recipe = new ShapelessRecipe(new NamespacedKey(instance,"experience_bottlerecipe"), ItemStack.of(Material.EXPERIENCE_BOTTLE,4));
        recipe.addIngredient(Material.GLASS_BOTTLE);
        recipe.addIngredient(Material.GLASS_BOTTLE);
        recipe.addIngredient(Material.GLASS_BOTTLE);
        recipe.addIngredient(Material.GLASS_BOTTLE);
        recipe.addIngredient(Material.LAPIS_LAZULI);
        recipe.setGroup("villanplus");
        Bukkit.addRecipe(recipe);

    }
}
