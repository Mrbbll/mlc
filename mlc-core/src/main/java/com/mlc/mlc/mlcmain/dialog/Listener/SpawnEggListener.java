package com.mlc.mlc.mlcmain.dialog.Listener;

import com.mlc.mlc.mlcmain.dialog.ExperienceMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

public final class SpawnEggListener implements Listener {
    private static boolean blocked(Player player, ItemStack item) {
        return item != null && item.getType().name().endsWith("_SPAWN_EGG")
                && !ExperienceMode.participatesInTesting(player.getUniqueId());
    }

    @EventHandler
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction().isRightClick() && blocked(event.getPlayer(), event.getItem())) {
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
            event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        }
    }

    @EventHandler
    public void onEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (blocked(player, player.getInventory().getItem(event.getHand()))) event.setCancelled(true);
    }

    @EventHandler
    public void onEntityAt(PlayerInteractAtEntityEvent event) {
        onEntity(event);
    }
}
