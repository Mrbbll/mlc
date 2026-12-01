package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.hook.economy.Moneyfilemanager;
import com.mlc.mlc.mlcmain.menu.Mlcmenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 渔市收购菜单（从 /menu 进入，不注册独立命令）。
 */
public final class FishMarketMenu implements Listener {

    private static final int SIZE = 54;
    private static final int PAGE_SIZE = 28;
    private static final int SLOT_GUIDE = 2;
    private static final int SLOT_FEATURED = 4;
    private static final int SLOT_BALANCE = 6;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_PREV = 48;
    private static final int SLOT_SELL_ALL = 49;
    private static final int SLOT_NEXT = 50;

    private record FishSlotEntry(int storageSlot, ItemStack stack, double price, boolean featured) {
    }

    private static final class Holder implements InventoryHolder {
        private final int page;
        private final List<FishSlotEntry> entries;
        private final Set<String> featuredIds;
        private Inventory inventory;

        private Holder(int page, List<FishSlotEntry> entries, Set<String> featuredIds) {
            this.page = page;
            this.entries = entries;
            this.featuredIds = featuredIds;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        open(player, 0);
    }

    public static void open(Player player, int requestedPage) {
        LocalDate today = LocalDate.now();
        List<FishSpecies> featuredList = FishSpecies.dailyFeatured(today);
        Set<String> featuredIds = new HashSet<>();
        for (FishSpecies species : featuredList) {
            featuredIds.add(species.id());
        }

        ItemStack[] storage = player.getInventory().getStorageContents();
        List<FishSlotEntry> entries = new ArrayList<>();
        BigDecimal totalValue = BigDecimal.ZERO;

        for (int i = 0; i < storage.length; i++) {
            ItemStack item = storage[i];
            if (!FishItemFactory.isCustomFish(item)) continue;
            double price = FishItemFactory.calculateSellPrice(item, featuredIds);
            if (price <= 0.0) continue;
            String fishId = FishItemFactory.getFishId(item);
            boolean isFeatured = fishId != null && featuredIds.contains(fishId);
            entries.add(new FishSlotEntry(i, item, price, isFeatured));
            totalValue = totalValue.add(BigDecimal.valueOf(price));
        }

        int maxPage = entries.isEmpty() ? 0 : (entries.size() - 1) / PAGE_SIZE;
        int page = Math.max(0, Math.min(requestedPage, maxPage));

        Holder holder = new Holder(page, entries, featuredIds);
        Inventory inv = Bukkit.createInventory(holder, SIZE,
                miniMessage.deserialize("<#6ee7ff>渔市收购 <#71877a>· 出售鱼获"));
        holder.inventory = inv;

        ItemStack border = button(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < SIZE; slot++) {
            if (slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8) {
                inv.setItem(slot, border);
            }
        }

        inv.setItem(SLOT_GUIDE, button(
                Material.FISHING_ROD,
                "<#b8ffde>渔市收购说明",
                "<#aab8b0>· 左键上方鱼获图标即可单条出售",
                "<#aab8b0>· 也可以直接点击下方自己背包中的鱼出售",
                "<#aab8b0>· 点击正下方 <#ffd166>一键全部出售 <#aab8b0>快速清仓"
        ));

        String multText = FishItemFactory.formatPrice(FishSpecies.pricing().featuredMultiplier()) + "x";
        List<String> featuredLore = new ArrayList<>();
        featuredLore.add("<#aab8b0>今日以下鱼种收购价享 <#ffd166>" + multText + " <#aab8b0>加成：");
        if (featuredList.isEmpty()) {
            featuredLore.add("<#71877a>今日暂未开启高价收购榜");
        } else {
            for (FishSpecies species : featuredList) {
                featuredLore.add(species.rarity().colorTag() + "· " + species.displayName()
                        + " <#71877a>(" + species.conditionLabel() + ")");
            }
        }
        inv.setItem(SLOT_FEATURED, button(
                Material.GOLD_INGOT,
                "<#ffd166>今日高价收购榜 (" + multText + ")",
                featuredLore.toArray(String[]::new)
        ));

        double balance = Moneyfilemanager.getPlayerMoney(player.getUniqueId());
        inv.setItem(SLOT_BALANCE, button(
                Material.EMERALD,
                "<#7CFF4D>当前钱包余额",
                "<#ffd166>" + FishItemFactory.formatPrice(balance) + " 水晶币"
        ));

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < entries.size(); i++) {
            FishSlotEntry entry = entries.get(start + i);
            ItemStack icon = entry.stack.clone();
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(line(" "));
            lore.add(line(entry.featured
                    ? "<#ffd166>★ 今日高价收购 (" + multText + ")：" + FishItemFactory.formatPrice(entry.price) + " 水晶币"
                    : "<#b8ffde>当前收购价：<#ffd166>" + FishItemFactory.formatPrice(entry.price) + " 水晶币"));
            lore.add(line("<#7CFF4D>» 点击立即出售此鱼"));
            meta.lore(lore);
            icon.setItemMeta(meta);
            inv.setItem(contentSlot(i), icon);
        }

        inv.setItem(SLOT_BACK, button(
                Material.ARROW,
                "<#b8ffde>« 返回快捷菜单",
                "<#aab8b0>返回 MLC 主菜单"
        ));

        if (page > 0) {
            inv.setItem(SLOT_PREV, button(Material.SPECTRAL_ARROW, "<#b8ffde>上一页"));
        }
        if (start + PAGE_SIZE < entries.size()) {
            inv.setItem(SLOT_NEXT, button(Material.SPECTRAL_ARROW, "<#b8ffde>下一页"));
        }

        String totalText = FishItemFactory.formatPrice(totalValue.setScale(2, RoundingMode.HALF_UP).doubleValue());
        inv.setItem(SLOT_SELL_ALL, button(
                entries.isEmpty() ? Material.BUCKET : Material.CHEST,
                entries.isEmpty() ? "<#aab8b0>背包暂无可出售的鱼" : "<#ffd166>一键出售全部鱼获",
                "<#aab8b0>待售鱼获：<#d8e3dc>" + entries.size() + " 条",
                "<#aab8b0>预计收入：<#ffd166>" + totalText + " 水晶币",
                entries.isEmpty() ? "<#71877a>去水边钓几条鱼再来吧" : "<#7CFF4D>» 点击全部卖出"
        ));

        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int raw = event.getRawSlot();
        if (raw < 0) return;

        if (raw >= SIZE) {
            if (event.getClickedInventory() != player.getInventory()) return;
            sellSingleSlot(player, event.getSlot(), holder.page);
            return;
        }

        switch (raw) {
            case SLOT_BACK -> Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline()) Mlcmenu.open(player);
            });
            case SLOT_PREV -> {
                if (holder.page > 0) refresh(player, holder.inventory, holder.page - 1);
            }
            case SLOT_NEXT -> {
                if ((holder.page + 1) * PAGE_SIZE < holder.entries.size()) {
                    refresh(player, holder.inventory, holder.page + 1);
                }
            }
            case SLOT_SELL_ALL -> sellAll(player, holder.page);
            default -> {
                int idx = contentIndex(raw);
                if (idx >= 0) {
                    int entryIndex = holder.page * PAGE_SIZE + idx;
                    if (entryIndex < holder.entries.size()) {
                        sellSingleSlot(player, holder.entries.get(entryIndex).storageSlot(), holder.page);
                    }
                }
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private void sellSingleSlot(Player player, int storageSlot, int currentPage) {
        if (storageSlot < 0 || storageSlot >= player.getInventory().getStorageContents().length) return;
        ItemStack item = player.getInventory().getItem(storageSlot);
        if (!FishItemFactory.isCustomFish(item)) return;

        Set<String> featuredIds = todayFeaturedIds();
        double price = FishItemFactory.calculateSellPrice(item, featuredIds);
        if (price <= 0.0) return;

        if (!depositMoney(player.getUniqueId(), price)) {
            player.sendMessage(line("<#ff8a80>出售失败：经济系统保存异常，请稍后再试。"));
            return;
        }

        player.getInventory().setItem(storageSlot, null);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
        player.sendMessage(line("<#b8ffde>[渔市] <#d8e3dc>已出售 ")
                .append(item.displayName())
                .append(line("<#d8e3dc>，获得 <#ffd166>" + FishItemFactory.formatPrice(price) + " 水晶币<#d8e3dc>。")));
        refresh(player, player.getOpenInventory().getTopInventory(), currentPage);
    }

    private void sellAll(Player player, int currentPage) {
        Set<String> featuredIds = todayFeaturedIds();
        ItemStack[] storage = player.getInventory().getStorageContents();
        List<Integer> slots = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;

        for (int i = 0; i < storage.length; i++) {
            ItemStack item = storage[i];
            if (!FishItemFactory.isCustomFish(item)) continue;
            double price = FishItemFactory.calculateSellPrice(item, featuredIds);
            if (price <= 0.0) continue;
            slots.add(i);
            total = total.add(BigDecimal.valueOf(price));
        }

        if (slots.isEmpty()) {
            player.sendMessage(line("<#ffd166>你的背包里没有可出售的鱼获。"));
            return;
        }

        double payment = total.setScale(2, RoundingMode.HALF_UP).doubleValue();
        if (!depositMoney(player.getUniqueId(), payment)) {
            player.sendMessage(line("<#ff8a80>出售失败：经济系统保存异常，请稍后再试。"));
            return;
        }

        for (int slot : slots) {
            storage[slot] = null;
        }
        player.getInventory().setStorageContents(storage);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.75f, 1.35f);
        player.sendMessage(line("<#b8ffde>[渔市] <#d8e3dc>成功出售 <#ffd166>" + slots.size()
                + " 条<#d8e3dc>鱼获，共获得 <#ffd166>" + FishItemFactory.formatPrice(payment) + " 水晶币<#d8e3dc>！"));
        refresh(player, player.getOpenInventory().getTopInventory(), currentPage);
    }

    private static boolean depositMoney(UUID uid, double amount) {
        double current = Moneyfilemanager.getPlayerMoney(uid);
        double updated = BigDecimal.valueOf(current)
                .add(BigDecimal.valueOf(amount))
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
        if (!Double.isFinite(updated)) return false;
        return Moneyfilemanager.trySetPlayerMoney(uid, updated);
    }

    private static Set<String> todayFeaturedIds() {
        Set<String> ids = new HashSet<>();
        for (FishSpecies species : FishSpecies.dailyFeatured(LocalDate.now())) {
            ids.add(species.id());
        }
        return ids;
    }

    private static void refresh(Player player, Inventory expectedTop, int page) {
        Bukkit.getScheduler().runTask(Mlc.instance, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(expectedTop)) {
                open(player, page);
            }
        });
    }

    private static int contentSlot(int index) {
        return 10 + (index / 7) * 9 + (index % 7);
    }

    private static int contentIndex(int rawSlot) {
        int row = rawSlot / 9;
        int col = rawSlot % 9;
        if (row < 1 || row > 4 || col < 1 || col > 7) return -1;
        return (row - 1) * 7 + (col - 1);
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
