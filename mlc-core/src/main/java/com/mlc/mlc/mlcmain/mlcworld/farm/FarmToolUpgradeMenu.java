package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropItemFactory;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmToolTier;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 农场农具升级铁匠台 GUI（{@code /farm upgrade}，支持锄头与水壶铁→铜→金→秘银原地升级）。
 */
public final class FarmToolUpgradeMenu implements Listener {
    private static final int SIZE = 27;
    private static final int SLOT_HOE_CUR = 10;
    private static final int SLOT_HOE_UP = 11;
    private static final int SLOT_INFO = 13;
    private static final int SLOT_CAN_CUR = 15;
    private static final int SLOT_CAN_UP = 16;
    private static final int SLOT_BACK = 18;
    private static final int SLOT_BALANCE = 22;

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        if (!player.hasPermission("mlc.op")) {
            player.sendMessage(line("<#ffb4a8>农具升级功能目前仅对管理员开放。"));
            return;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            player.sendMessage(line("<#ffb4a8>作物系统尚未初始化。"));
            return;
        }

        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, SIZE, line("<#ffd166>农具升级工坊"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        refresh(player, cropService, inv);
        player.openInventory(inv);
    }

    private static void refresh(Player player, CropService cropService, Inventory inv) {
        CropItemFactory factory = cropService.itemFactory();
        int hoeSlot = findToolSlot(player, factory, CropItemFactory.TOOL_HOE);
        int canSlot = findToolSlot(player, factory, CropItemFactory.TOOL_WATERING_CAN);

        // 左侧：锄头当前与升级按钮
        if (hoeSlot >= 0) {
            ItemStack curHoe = player.getInventory().getItem(hoeSlot);
            FarmToolTier tier = factory.toolTier(curHoe);
            inv.setItem(SLOT_HOE_CUR, curHoe.clone());
            FarmToolTier next = tier.next();
            if (next != null) {
                inv.setItem(SLOT_HOE_UP, icon(Material.ANVIL,
                        "<#ffd166><b>升级至 " + next.hoeDisplayName(),
                        "<#aab8b0>当前：<" + tier.colorHex() + ">" + tier.hoeDisplayName() + " (" + tier.areaLabel() + ")",
                        "<#aab8b0>升级后：<" + next.colorHex() + ">" + next.hoeDisplayName() + " (<#b8ffde>" + next.areaLabel() + "<#aab8b0>)",
                        "<#71877a>升级费用：<#ffd166>" + formatPrice(next.hoeUpgradeCost()) + " 水晶币",
                        "",
                        "<#b8ffde>点击立即升级"));
            } else {
                inv.setItem(SLOT_HOE_UP, icon(Material.NETHER_STAR,
                        "<#c792ff><b>锄头已达最高等级",
                        "<#aab8b0>当前范围：<#ffd166>" + tier.areaLabel()));
            }
        } else {
            inv.setItem(SLOT_HOE_CUR, icon(Material.BARRIER,
                    "<#ffb4a8>未检测到农场锄头",
                    "<#aab8b0>请先在种子商店购买农场铁锄并放进背包"));
            inv.setItem(SLOT_HOE_UP, icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<#71877a>无可升级锄头"));
        }

        // 中间说明
        inv.setItem(SLOT_INFO, icon(Material.SMITHING_TABLE,
                "<#ffd166><b>升级档位一览",
                "<#d8e3dc>Lv.1 铁制：<#aab8b0>1×1 · 水壶容量 16",
                "<#e89c54>Lv.2 铜制：<#aab8b0>1×3 · 水壶容量 28",
                "<#ffd166>Lv.3 黄金：<#aab8b0>3×3 · 水壶容量 48",
                "<#c792ff>Lv.4 秘银：<#aab8b0>3×5 · 水壶容量 80",
                "<#71877a>优先识别主手，其次识别背包中的农具"));

        // 右侧：水壶当前与升级按钮
        if (canSlot >= 0) {
            ItemStack curCan = player.getInventory().getItem(canSlot);
            FarmToolTier tier = factory.toolTier(curCan);
            inv.setItem(SLOT_CAN_CUR, curCan.clone());
            FarmToolTier next = tier.next();
            if (next != null) {
                inv.setItem(SLOT_CAN_UP, icon(Material.ANVIL,
                        "<#76baff><b>升级至 " + next.canDisplayName(),
                        "<#aab8b0>当前：<" + tier.colorHex() + ">" + tier.canDisplayName()
                                + " (" + tier.areaLabel() + " · " + tier.canCapacity() + "水)",
                        "<#aab8b0>升级后：<" + next.colorHex() + ">" + next.canDisplayName()
                                + " (<#b8ffde>" + next.areaLabel() + " · " + next.canCapacity() + "水<#aab8b0>)",
                        "<#71877a>升级费用：<#ffd166>" + formatPrice(next.canUpgradeCost()) + " 水晶币",
                        "<#71877a>升级后自动补满水量",
                        "",
                        "<#b8ffde>点击立即升级"));
            } else {
                inv.setItem(SLOT_CAN_UP, icon(Material.NETHER_STAR,
                        "<#c792ff><b>水壶已达最高等级",
                        "<#aab8b0>当前范围：<#ffd166>" + tier.areaLabel() + " · 容量 " + tier.canCapacity()));
            }
        } else {
            inv.setItem(SLOT_CAN_CUR, icon(Material.BARRIER,
                    "<#ffb4a8>未检测到农场水壶",
                    "<#aab8b0>请先在种子商店购买铁制水壶并放进背包"));
            inv.setItem(SLOT_CAN_UP, icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<#71877a>无可升级水壶"));
        }

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回种子商店"));
        Economy eco = economy();
        String bal = eco != null ? formatPrice(eco.getBalance(player)) + " 水晶币" : "经济未就绪";
        inv.setItem(SLOT_BALANCE, icon(Material.GOLD_INGOT, "<#ffd166>当前余额", "<#d8e3dc>" + bal));
    }

    public static void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() == null || !event.getClickedInventory().equals(holder.inventory)) {
            return;
        }
        if (!player.hasPermission("mlc.op")) {
            player.closeInventory();
            return;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            player.closeInventory();
            return;
        }
        int slot = event.getRawSlot();
        if (slot == SLOT_BACK) {
            FarmShopMenu.open(player);
        } else if (slot == SLOT_HOE_UP) {
            attemptUpgrade(player, cropService, holder.inventory, CropItemFactory.TOOL_HOE);
        } else if (slot == SLOT_CAN_UP) {
            attemptUpgrade(player, cropService, holder.inventory, CropItemFactory.TOOL_WATERING_CAN);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private static void attemptUpgrade(Player player, CropService cropService, Inventory inv, String toolType) {
        CropItemFactory factory = cropService.itemFactory();
        int targetSlot = findToolSlot(player, factory, toolType);
        if (targetSlot < 0) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return;
        }
        ItemStack existing = player.getInventory().getItem(targetSlot);
        FarmToolTier cur = factory.toolTier(existing);
        FarmToolTier next = cur.next();
        if (next == null) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return;
        }

        Economy eco = economy();
        if (eco == null) {
            player.sendMessage(line("<#ffb4a8>经济服务不可用，无法升级农具。"));
            return;
        }
        boolean isHoe = CropItemFactory.TOOL_HOE.equals(toolType);
        double cost = isHoe ? next.hoeUpgradeCost() : next.canUpgradeCost();
        if (eco.getBalance(player) < cost) {
            player.sendMessage(line("<#ffb4a8>余额不足，需要 <#ffd166>" + formatPrice(cost) + " <#ffb4a8>水晶币。"));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return;
        }
        var resp = eco.withdrawPlayer(player, cost);
        if (!resp.transactionSuccess()) {
            player.sendMessage(line("<#ffb4a8>扣款失败：" + resp.errorMessage));
            return;
        }

        ItemStack upgraded = isHoe
                ? factory.createHoe(next)
                : factory.createWateringCan(next, next.canCapacity());
        player.getInventory().setItem(targetSlot, upgraded);
        player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 1.2f);
        player.sendMessage(line("<#b8ffde>农具升级成功！已升级为 <" + next.colorHex() + "><b>"
                + (isHoe ? next.hoeDisplayName() : next.canDisplayName()) + "</b>"
                + " <#aab8b0>（范围 " + next.areaLabel()
                + (isHoe ? "" : "，容量 " + next.canCapacity()) + "）"));
        refresh(player, cropService, inv);
    }

    private static int findToolSlot(Player player, CropItemFactory factory, String toolType) {
        PlayerInventory pInv = player.getInventory();
        int heldSlot = pInv.getHeldItemSlot();
        ItemStack held = pInv.getItem(heldSlot);
        if (toolType.equals(factory.toolId(held))) {
            return heldSlot;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack stack = pInv.getItem(i);
            if (toolType.equals(factory.toolId(stack))) {
                return i;
            }
        }
        return -1;
    }

    private static Economy economy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
    }

    private static ItemStack icon(Material mat, String name, String... loreLines) {
        ItemStack item = ItemStack.of(mat, 1);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line(name));
        if (loreLines.length > 0) {
            List<Component> lore = new ArrayList<>(loreLines.length);
            for (String s : loreLines) {
                lore.add(line(s));
            }
            meta.lore(lore);
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String mm) {
        return miniMessage.deserialize("<!i>" + mm);
    }

    private static String formatPrice(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001) {
            return String.format(Locale.ROOT, "%.0f", v);
        }
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
