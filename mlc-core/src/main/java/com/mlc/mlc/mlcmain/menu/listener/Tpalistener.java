package com.mlc.mlc.mlcmain.menu.listener;

import com.mlc.mlc.mlcmain.menu.Mlcmenu;
import com.mlc.mlc.mlcmain.menu.Tpagui;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import static com.mlc.mlc.Mlc.instance;

public class Tpalistener implements Listener {

    @EventHandler
    public void onTpaGuiClick(InventoryClickEvent e) {
        Inventory inv = e.getView().getTopInventory();
        if (!(inv.getHolder() instanceof Tpagui.TpaHolder holder)) {
            return;
        }
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player player)) {
            return;
        }

        int slot = e.getRawSlot();
        if (slot < 0 || slot >= inv.getSize()) {
            return;
        }

        if (slot == Tpagui.SLOT_BACK) {
            Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) {
                    Mlcmenu.open(player);
                }
            });
            return;
        }

        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) {
            return;
        }

        if (slot == Tpagui.SLOT_PREV && holder.page() > 1) {
            Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) {
                    Tpagui.open(player, holder.page() - 1);
                }
            });
            return;
        }

        if (slot == Tpagui.SLOT_NEXT && clicked.getType() == Material.SPECTRAL_ARROW) {
            Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) {
                    Tpagui.open(player, holder.page() + 1);
                }
            });
            return;
        }

        if (clicked.getType() == Material.PLAYER_HEAD && clicked.getItemMeta() instanceof SkullMeta skullMeta) {
            OfflinePlayer target = skullMeta.getOwningPlayer();
            if (target != null && target.getName() != null) {
                String targetName = target.getName();
                if (targetName.equalsIgnoreCase(player.getName())) {
                    return;
                }
                player.closeInventory();
                player.performCommand("tpa " + targetName);
            }
        }
    }

    @EventHandler
    public void onTpaGuiDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Tpagui.TpaHolder) {
            event.setCancelled(true);
        }
    }
}
