package com.mlc.mlc.mlcmain.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 传送请求玩家选择界面。
 */
public final class Tpagui {

    public static final int GUI_SIZE = 54;
    public static final int PAGE_SIZE = 28;
    public static final int SLOT_INFO = 4;
    public static final int SLOT_BACK = 45;
    public static final int SLOT_PREV = 48;
    public static final int SLOT_NEXT = 50;

    public static final class TpaHolder implements InventoryHolder {
        private final int page;
        private Inventory inventory;

        private TpaHolder(int page) {
            this.page = page;
        }

        public int page() {
            return page;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private Tpagui() {
    }

    public static void open(Player player) {
        open(player, 1);
    }

    public static void open(Player player, int requestedPage) {
        List<Player> onlinePlayers = Bukkit.getOnlinePlayers().stream()
                .filter(p -> !p.equals(player))
                .collect(Collectors.toList());

        int totalPages = Math.max(1, (onlinePlayers.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(1, Math.min(requestedPage, totalPages));

        TpaHolder holder = new TpaHolder(page);
        Inventory inv = Bukkit.createInventory(holder, GUI_SIZE,
                miniMessage.deserialize("<#b8ffde>传送请求 <#71877a>· 选择玩家"));
        holder.inventory = inv;

        ItemStack border = button(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < GUI_SIZE; slot++) {
            if (slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8) {
                inv.setItem(slot, border);
            }
        }

        if (onlinePlayers.isEmpty()) {
            inv.setItem(SLOT_INFO, button(
                    Material.ENDER_PEARL,
                    "<#b8ffde>传送请求",
                    "<#aab8b0>当前没有其他在线玩家",
                    "<#71877a>第 <#ffd166>1 <#71877a>/ <#ffd166>1 <#71877a>页"
            ));
        } else {
            int firstIdx = (page - 1) * PAGE_SIZE;
            int lastIdx = Math.min(firstIdx + PAGE_SIZE, onlinePlayers.size());
            inv.setItem(SLOT_INFO, button(
                    Material.ENDER_PEARL,
                    "<#b8ffde>传送请求",
                    "<#aab8b0>在线可传送玩家：<#d8e3dc>" + onlinePlayers.size() + " 人",
                    "<#aab8b0>当前显示第 <#ffd166>" + (firstIdx + 1) + " - " + lastIdx
                            + " <#aab8b0>位 · 第 <#ffd166>" + page + " / " + totalPages + " <#aab8b0>页"
            ));
            for (int i = firstIdx; i < lastIdx; i++) {
                inv.setItem(contentSlot(i - firstIdx), createPlayerHead(onlinePlayers.get(i)));
            }
        }

        inv.setItem(SLOT_BACK, button(
                Material.ARROW,
                "<#b8ffde>« 返回快捷菜单",
                "<#aab8b0>返回 MLC 主菜单"
        ));

        if (page > 1) {
            inv.setItem(SLOT_PREV, button(
                    Material.SPECTRAL_ARROW,
                    "<#b8ffde>上一页",
                    "<#aab8b0>跳转到第 <#ffd166>" + (page - 1) + " <#aab8b0>页"
            ));
        }
        if (page < totalPages) {
            inv.setItem(SLOT_NEXT, button(
                    Material.SPECTRAL_ARROW,
                    "<#b8ffde>下一页",
                    "<#aab8b0>跳转到第 <#ffd166>" + (page + 1) + " <#aab8b0>页"
            ));
        }

        player.openInventory(inv);
    }

    private static ItemStack createPlayerHead(Player target) {
        ItemStack head = ItemStack.of(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(target);
        meta.displayName(line("<#ffd166>" + miniMessage.escapeTags(target.getName())));
        meta.lore(List.of(
                line("<#aab8b0>点击向该玩家发送传送请求"),
                line("<#b8ffde>» 传送到 <#d8e3dc>" + miniMessage.escapeTags(target.getName()))
        ));
        head.setItemMeta(meta);
        return head;
    }

    private static int contentSlot(int index) {
        return 10 + (index / 7) * 9 + (index % 7);
    }

    private static Component line(String text) {
        return miniMessage.deserialize("<!i>" + text);
    }

    private static ItemStack button(Material material, String name, String... loreLines) {
        ItemStack item = ItemStack.of(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name));
        if (loreLines.length > 0) {
            List<Component> lore = new ArrayList<>(loreLines.length);
            for (String s : loreLines) {
                lore.add(line(s));
            }
            meta.lore(lore);
        }
        item.setItemMeta(meta);
        return item;
    }
}
