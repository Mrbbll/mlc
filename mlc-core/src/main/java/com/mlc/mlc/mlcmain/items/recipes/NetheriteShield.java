package com.mlc.mlc.mlcmain.items.recipes;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.SmithingTransformRecipe;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems.netheriteShield;

public final class NetheriteShield implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey(instance, "netherite_shield");

    private NetheriteShield() {
    }

    public static void registerRecipe() {
        Bukkit.addRecipe(new SmithingTransformRecipe(
                KEY, netheriteShield.clone(),
                new RecipeChoice.MaterialChoice(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                new RecipeChoice.MaterialChoice(Material.SHIELD),
                new RecipeChoice.MaterialChoice(Material.NETHERITE_INGOT)
        ));
        Bukkit.getPluginManager().registerEvents(new NetheriteShield(), instance);
    }

    @EventHandler
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        // 升级后仍是 SHIELD，避免重复消耗模板和下界合金锭。
        if (!(event.getInventory().getRecipe() instanceof SmithingTransformRecipe recipe)
                || !KEY.equals(recipe.getKey())) return;
        ItemStack base = event.getInventory().getInputEquipment();
        if (base != null && base.getPersistentDataContainer().has(KEY)) {
            event.setResult(null);
        }
    }
}
