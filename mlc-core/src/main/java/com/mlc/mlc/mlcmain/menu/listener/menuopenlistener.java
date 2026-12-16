package com.mlc.mlc.mlcmain.menu.listener;

import com.mlc.mlc.mlcmain.lobby.LobbyWorld;
import com.mlc.mlc.mlcmain.fish.FishMarketMenu;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.mlcmain.menu.Mlcmenu;
import com.mlc.mlc.mlcmain.menu.BuybackShop;
import com.mlc.mlc.mlcmain.mlcitem.itemgui.Gui;
import com.mlc.mlc.mlcmain.menu.Tpagui;
import com.mlc.mlc.mlcmain.menu.RecipeMenu;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticMenu;
import com.mlc.mlc.mlcmain.menu.WalletMenu;
import com.mlc.mlc.mlcmain.menu.chatformatmenu;
import org.bukkit.Bukkit;

import static com.mlc.mlc.Mlc.instance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.Inventory;

public class menuopenlistener implements Listener {

    /**
     * 玩家潜行+按F键(交换副手)打开菜单
     */
    @EventHandler
    public void onopen(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (player.isSneaking()) {
            if (player.getWorld().getName().startsWith("ta_")) {
                event.setCancelled(true);
                player.sendMessage(TaText.line("<#ffb4a8>总力战出战期间不能打开快捷菜单。"));
                return;
            }
            Mlcmenu.open(player);
            event.setCancelled(true);
        }
    }

    /**
     * 处理菜单点击事件，执行对应的服务器指令
     */
    @EventHandler
    public void onclick(InventoryClickEvent e) {
        Player player = (Player) e.getWhoClicked();
        Inventory inv = e.getInventory();

        // 检查是否是我们菜单的点击
        if (!Mlcmenu.isMenu(inv)) {
            return;
        }

        // 取消点击事件，防止玩家移动物品
        e.setCancelled(true);

        // 无效槽位检查
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= inv.getSize() || inv.getItem(slot) == null || inv.getItem(slot).isEmpty()) {
            return;
        }

        // 处理功能按钮点击
        switch (slot) {
            case Mlcmenu.SLOT_RTP:
                player.closeInventory();
                player.performCommand("rtp");
                break;

            case Mlcmenu.SLOT_TPA:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) Tpagui.open(player);
                });
                break;
                

            case Mlcmenu.SLOT_MONEY:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) WalletMenu.open(player);
                });
                break;

            case Mlcmenu.SLOT_MAIL:
                player.closeInventory();
                player.performCommand("mail");
                break;

            case Mlcmenu.SLOT_WEBSITE:
                player.closeInventory();
                sendUrlToChat(player,
                        "» 点击打开 MLC 官网（网页地图 & 在线文档）",
                        "打开 https://mrbbll.github.io/mlcweb/#/",
                        Mlcmenu.WEBSITE_URL);
                break;

            case Mlcmenu.SLOT_ITEMSHOW:
                player.closeInventory();
                player.performCommand("item");
                break;
            case Mlcmenu.SLOT_LOBBY:
                player.teleport(LobbyWorld.lobbyworld.getSpawnLocation());
                break;
            case Mlcmenu.SLOT_SHOP:
                player.closeInventory();
                player.performCommand("shop");
                break;
            case Mlcmenu.SLOT_BUYBACK:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) BuybackShop.open(player);
                });
                break;
            case Mlcmenu.SLOT_RECIPE:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) RecipeMenu.open(player);
                });
                break;

            case Mlcmenu.SLOT_ITEMS:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) Gui.open(player);
                });
                break;

            case Mlcmenu.SLOT_CHAT_FORMAT:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) chatformatmenu.open(player);
                });
                break;

            case Mlcmenu.SLOT_TOTAL_ASSAULT:
                // 等当前点击事件结束后再打开新界面，沿用 /ta 的入口和状态判断。
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) {
                        player.closeInventory();
                        player.performCommand("ta");
                    }
                });
                break;

            case Mlcmenu.SLOT_BOT:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv))
                        com.mlc.mlcbot.MlcBot.openMenu(player, Mlcmenu::open);
                });
                break;

            case Mlcmenu.SLOT_FISH_MARKET:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) {
                        FishMarketMenu.open(player);
                    }
                });
                break;

            case Mlcmenu.SLOT_COSMETICS:
                Bukkit.getScheduler().runTask(instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(inv)) {
                        CosmeticMenu.open(player);
                    }
                });
                break;

            default:
                // 点击边框或其他区域，不做处理
                break;
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (Mlcmenu.isMenu(event.getView().getTopInventory())
                && event.getRawSlots().stream().anyMatch(slot -> slot < event.getView().getTopInventory().getSize())) {
            event.setCancelled(true);
        }
    }

    /**
     * 向玩家聊天栏发送可点击的超链接
     * @param player 目标玩家
     * @param mainText 主文本
     * @param hoverText 鼠标悬浮提示
     * @param url 目标链接
     */
    private void sendUrlToChat(Player player, String mainText, String hoverText, String url) {
        player.sendMessage(
                Component.text()
                        .append(Component.text("[MLC] ", TextColor.fromHexString("#ffa621")))
                        .append(Component.text(mainText, TextColor.fromHexString("#e5fe67")))
                        .hoverEvent(Component.text(hoverText))
                        .clickEvent(ClickEvent.openUrl(url))
        );
    }
}
