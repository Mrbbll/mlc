package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.Season;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenuSkin;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 全服鱼王与鱼种体长纪录榜 GUI（{@code /farm fish records}）。
 */
public final class SeasonalFishRecordsMenu implements Listener {
    private static final int SIZE = 54;
    private static final int SLOT_TAB_SPRING = 2;
    private static final int SLOT_TAB_SUMMER = 3;
    private static final int SLOT_TROPHY = 4;
    private static final int SLOT_TAB_AUTUMN = 5;
    private static final int SLOT_TAB_WINTER = 6;
    private static final int SLOT_BACK = 49;

    private static final int[] FISH_SLOTS = {
            20, 21, 22, 23, 24,
            29, 30, 31, 32, 33
    };

    private static final class Holder implements InventoryHolder {
        private final Season selectedSeason;
        private Inventory inventory;

        private Holder(Season selectedSeason) {
            this.selectedSeason = selectedSeason;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        SeasonalFishingService service = SeasonalFishingService.instance();
        open(player, service != null ? service.currentSeason() : Season.SPRING);
    }

    public static void open(Player player, Season selectedSeason) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>全服鱼王纪录榜目前仅对管理员开放。"));
            return;
        }
        SeasonalFishingService service = SeasonalFishingService.instance();
        if (service == null) {
            player.sendMessage(line("<#ffb4a8>季节性钓鱼系统尚未初始化。"));
            return;
        }
        Season active = selectedSeason == null ? service.currentSeason() : selectedSeason;

        Holder holder = new Holder(active);
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.RECORDS.title(player, SIZE, "鱼王纪录 · " + active.displayName() + "季"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        Map<String, SeasonalFishDatabase.ServerRecord> records = service.allServerRecords();
        Set<String> hotToday = service.todayHotFishIds();

        inv.setItem(SLOT_TROPHY, icon(Material.PAPER,
                "<#ffd166><b>全服垂钓体长殿堂",
                "mlc:seasonal_gear/fish_trophy_king",
                "<#aab8b0>记录全服每种原创季节鱼的最大体长保持者",
                "<#71877a>已诞生全服纪录：<#b8ffde>" + records.size() + " / " + service.registry().all().size(),
                "<#71877a>打破纪录时将在农场世界广播喜报！"));

        inv.setItem(SLOT_TAB_SPRING, tabIcon(Season.SPRING, active, "mlc:crops/season_spring"));
        inv.setItem(SLOT_TAB_SUMMER, tabIcon(Season.SUMMER, active, "mlc:crops/season_summer"));
        inv.setItem(SLOT_TAB_AUTUMN, tabIcon(Season.AUTUMN, active, "mlc:crops/season_autumn"));
        inv.setItem(SLOT_TAB_WINTER, tabIcon(Season.WINTER, active, "mlc:crops/season_winter"));

        List<SeasonalFishDefinition> list = service.registry().bySeason(active);
        for (int i = 0; i < Math.min(list.size(), FISH_SLOTS.length); i++) {
            SeasonalFishDefinition def = list.get(i);
            SeasonalFishDatabase.ServerRecord rec = records.get(def.id());
            boolean isHot = hotToday.contains(def.id());
            inv.setItem(FISH_SLOTS[i], buildRecordCard(def, rec, isHot));
        }

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回季节鱼图鉴", null));
        player.openInventory(inv);
    }

    private static ItemStack buildRecordCard(SeasonalFishDefinition def,
                                             SeasonalFishDatabase.ServerRecord rec,
                                             boolean isHot) {
        ItemStack item = ItemStack.of(rec != null ? Material.PAPER : Material.GRAY_DYE, 1);
        ItemMeta meta = item.getItemMeta();
        if (rec != null) {
            meta.itemName(line((def.rarity() == SeasonalFishDefinition.Rarity.LEGENDARY ? "<#ffd166>♛ " : "")
                    + "<" + def.colorHex() + "><b>" + def.displayName()));
            NamespacedKey key = NamespacedKey.fromString(def.itemModel());
            if (key != null) {
                meta.setItemModel(key);
            }
            if (def.rarity().glint()) {
                meta.setEnchantmentGlintOverride(true);
            }
        } else {
            meta.itemName(line("<#71877a>" + def.displayName() + "（暂无纪录）"));
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));

        List<Component> lore = new ArrayList<>();
        lore.add(line("<#71877a>稀有度：<" + def.rarity().colorHex() + ">" + def.rarity().label()
                + " <#71877a>| 理论体长：<#d8e3dc>" + String.format(Locale.ROOT, "%.0f~%.0f cm", def.minCm(), def.maxCm())));
        if (isHot) {
            lore.add(line("<#ffd166>★ 今日热销渔获（收购价 ×1.35）"));
        }
        lore.add(line(" "));
        if (rec != null) {
            lore.add(line("<#ffd166>全服最大体长：<b>" + String.format(Locale.ROOT, "%.1f cm", rec.bestLengthCm())));
            lore.add(line("<#b8ffde>纪录保持者：" + rec.holderName()));
        } else {
            lore.add(line("<#aab8b0>全服尚无人钓获此鱼，等你来创造首个纪录！"));
        }
        meta.lore(lore);
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack tabIcon(Season season, Season active, String model) {
        boolean selected = season == active;
        ItemStack item = icon(Material.PAPER,
                (selected ? "<#ffd166>▶ " : "<#d8e3dc>") + "<b>" + season.displayName() + "纪录",
                model,
                selected ? "<#b8ffde>正在查看" : "<#71877a>点击切换至" + season.displayName());
        if (selected) {
            ItemMeta meta = item.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            item.setItemMeta(meta);
        }
        return item;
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
        int slot = event.getRawSlot();
        if (slot == SLOT_BACK) {
            SeasonalFishCodexMenu.open(player);
        } else if (slot == SLOT_TAB_SPRING && holder.selectedSeason != Season.SPRING) {
            open(player, Season.SPRING);
        } else if (slot == SLOT_TAB_SUMMER && holder.selectedSeason != Season.SUMMER) {
            open(player, Season.SUMMER);
        } else if (slot == SLOT_TAB_AUTUMN && holder.selectedSeason != Season.AUTUMN) {
            open(player, Season.AUTUMN);
        } else if (slot == SLOT_TAB_WINTER && holder.selectedSeason != Season.WINTER) {
            open(player, Season.WINTER);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private static ItemStack icon(Material mat, String name, String modelKey, String... loreLines) {
        ItemStack item = ItemStack.of(mat, 1);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line(name));
        if (modelKey != null && !modelKey.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(modelKey);
            if (key != null) {
                meta.setItemModel(key);
            }
        }
        if (loreLines.length > 0) {
            List<Component> lore = new ArrayList<>(loreLines.length);
            for (String s : loreLines) {
                lore.add(line(s));
            }
            meta.lore(lore);
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String mm) {
        return miniMessage.deserialize("<!i>" + mm);
    }
}
