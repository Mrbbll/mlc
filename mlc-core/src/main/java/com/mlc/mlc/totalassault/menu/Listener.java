package com.mlc.mlc.totalassault.menu;

import com.mlc.mlc.totalassault.shop.TaShopMenu;
import org.bukkit.event.EventHandler;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

public class Listener implements org.bukkit.event.Listener {
    private final TaShopMenu shopMenu;

    public Listener(TaShopMenu shopMenu) {
        this.shopMenu = shopMenu;
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        tamenu.click(event);
        if (shopMenu != null) shopMenu.click(event);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        tamenu.drag(event);
        if (shopMenu != null) shopMenu.drag(event);
    }
}
