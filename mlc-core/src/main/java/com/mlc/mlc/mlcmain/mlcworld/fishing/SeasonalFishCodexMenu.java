package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenuSkin;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 季节性鱼类图鉴界面（支持春/夏/秋/冬 4 个季节分页，每页展示 10 种季节鱼）。
 */
public final class SeasonalFishCodexMenu implements Listener {
    private static final int SIZE = 54;
    private static final int SLOT_TAB_SPRING = 2;
    private static final int SLOT_TAB_SUMMER = 3;
    private static final int SLOT_INFO = 4;
    private static final int SLOT_TAB_AUTUMN = 5;
    private static final int SLOT_TAB_WINTER = 6;
    private static final int SLOT_TACKLE = 45;
    private static final int SLOT_RECORDS = 47;
    private static final int SLOT_BACK = 49;
    private static final int SLOT_MARKET = 51;
    private static final int SLOT_SHOP = 53;

    // 10 种鱼在界面中分两行居中排布（第 3 行 20..24、第 4 行 29..33）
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
        Season initial = service != null ? service.currentSeason() : Season.SPRING;
        open(player, initial);
    }

    public static void open(Player player, Season selectedSeason) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>季节钓鱼图鉴目前仅对管理员开放。"));
            return;
        }
        SeasonalFishingService service = SeasonalFishingService.instance();
        if (service == null) {
            player.sendMessage(line("<#ffb4a8>季节性钓鱼系统尚未初始化。"));
            return;
        }
        Season activeSeason = selectedSeason == null ? service.currentSeason() : selectedSeason;

        Holder holder = new Holder(activeSeason);
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.CODEX.title(player, SIZE, "垂钓图鉴 · " + activeSeason.displayName() + "季"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        Season currentSeason = service.currentSeason();
        int currentHour = service.currentHour();
        WeatherState currentWeather = service.currentWeather();
        Map<String, SeasonalFishDatabase.CodexEntry> codex = service.readOnlyCodex(player.getUniqueId());
        int totalSpecies = service.registry().all().size();

        String weatherModel = switch (currentWeather.condition()) {
            case THUNDER -> "mlc:crops/weather_storm";
            case RAIN -> "mlc:crops/weather_rain";
            case CLEAR -> "mlc:crops/weather_clear";
        };
        inv.setItem(SLOT_INFO, modelIcon(weatherModel,
                "<#6ad8ff><b>当前水域环境",
                "<#aab8b0>当前季节：<#ffd166>" + currentSeason.displayName(),
                "<#aab8b0>当前时段：<#d8e3dc>" + String.format(Locale.ROOT, "%02d:00", currentHour),
                "<#aab8b0>当前天气：<#8fd6ff>" + currentWeather.condition().displayName(),
                "<#71877a>总图鉴进度：<#b8ffde>" + codex.size() + " / " + totalSpecies));

        inv.setItem(SLOT_TAB_SPRING, buildSeasonTab(service, codex, Season.SPRING, activeSeason, currentSeason, "mlc:crops/season_spring"));
        inv.setItem(SLOT_TAB_SUMMER, buildSeasonTab(service, codex, Season.SUMMER, activeSeason, currentSeason, "mlc:crops/season_summer"));
        inv.setItem(SLOT_TAB_AUTUMN, buildSeasonTab(service, codex, Season.AUTUMN, activeSeason, currentSeason, "mlc:crops/season_autumn"));
        inv.setItem(SLOT_TAB_WINTER, buildSeasonTab(service, codex, Season.WINTER, activeSeason, currentSeason, "mlc:crops/season_winter"));

        List<SeasonalFishDefinition> list = service.registry().bySeason(activeSeason);
        for (int i = 0; i < Math.min(list.size(), FISH_SLOTS.length); i++) {
            SeasonalFishDefinition def = list.get(i);
            SeasonalFishDatabase.CodexEntry entry = codex.get(def.id());
            boolean caught = entry != null;
            boolean canCatchNow = def.matchesEnvironment(currentSeason, currentHour, currentWeather);
            inv.setItem(FISH_SLOTS[i], buildFishIcon(def, entry, caught, canCatchNow));
        }

        inv.setItem(SLOT_TACKLE, modelIcon("mlc:crops/farm_icon_tackle",
                "<#6ad8ff><b>钓具装配台",
                "<#aab8b0>给鱼竿装配鱼漂、鱼钩与鱼饵"));
        inv.setItem(SLOT_RECORDS, modelIcon("mlc:seasonal_gear/fish_trophy_king",
                "<#ffd166><b>全服鱼王体长纪录榜",
                "<#aab8b0>查看 40 种季节鱼的全服最大体长纪录",
                "<#71877a>点击打开纪录殿堂"));
        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场垂钓"));

        java.util.Set<String> hotIds = service.todayHotFishIds();
        List<String> hotLore = new ArrayList<>();
        hotLore.add("<#aab8b0>今日投入 /farm sell 出货箱享受 <#ffd166>×1.35 <#aab8b0>高价：");
        for (String hid : hotIds) {
            SeasonalFishDefinition hf = service.registry().get(hid);
            if (hf != null) {
                hotLore.add("<#ffd166>★ <" + hf.colorHex() + ">" + hf.displayName() + " <#71877a>(" + hf.rarity().label() + ")");
            }
        }
        inv.setItem(SLOT_MARKET, modelIcon("mlc:seasonal_gear/fish_market_board",
                "<#ffd166><b>今日渔获热销行情",
                hotLore.toArray(String[]::new)));
        inv.setItem(SLOT_SHOP, modelIcon("mlc:crops/farm_icon_shop",
                "<#ffd166><b>钓具商店",
                "<#aab8b0>购买各档次鱼竿与配件"));
        player.openInventory(inv);
    }

    private static ItemStack buildSeasonTab(SeasonalFishingService service,
                                            Map<String, SeasonalFishDatabase.CodexEntry> codex,
                                            Season season,
                                            Season activeSeason,
                                            Season currentSeason,
                                            String modelKey) {
        List<SeasonalFishDefinition> list = service.registry().bySeason(season);
        long unlocked = list.stream().filter(f -> codex.containsKey(f.id())).count();
        boolean selected = season == activeSeason;
        ItemStack tab = modelIcon(modelKey,
                (selected ? "<#ffd166>▶ " : "<#d8e3dc>") + "<b>" + season.displayName() + "鱼群",
                "<#71877a>本季收集：<#b8ffde>" + unlocked + " / " + list.size(),
                season == currentSeason ? "<#b8ffde>★ 当前正是" + season.displayName() + "！" : "<#aab8b0>非当前季节",
                selected ? "<#ffd166>正在查看" : "<#71877a>点击切换至" + season.displayName());
        if (selected) {
            ItemMeta meta = tab.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            tab.setItemMeta(meta);
        }
        return tab;
    }

    private static ItemStack buildFishIcon(SeasonalFishDefinition def,
                                           SeasonalFishDatabase.CodexEntry entry,
                                           boolean caught,
                                           boolean canCatchNow) {
        ItemStack item = ItemStack.of(caught ? Material.PAPER : Material.GRAY_DYE, 1);
        ItemMeta meta = item.getItemMeta();
        if (caught) {
            meta.itemName(line("<" + def.colorHex() + "><b>" + def.displayName()));
            NamespacedKey modelKey = NamespacedKey.fromString(def.itemModel());
            if (modelKey != null) {
                meta.setItemModel(modelKey);
            }
            if (def.rarity().glint()) {
                meta.setEnchantmentGlintOverride(true);
            }
        } else {
            meta.itemName(line("<#71877a>??? (" + def.rarity().label() + ")"));
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));

        List<Component> lore = new ArrayList<>();
        if (caught) {
            lore.add(line("<#aab8b0>" + def.description()));
            lore.add(line(" "));
        }
        lore.add(line("<#71877a>稀有度：<" + def.rarity().colorHex() + ">" + def.rarity().label()));
        lore.add(line("<#71877a>出没条件：<#d8e3dc>" + def.seasonLabel()
                + " · " + def.timeWindow().label() + " · " + def.weatherRule().label()));
        lore.add(line("<#71877a>当前可钓：" + (canCatchNow ? "<#b8ffde>✔ 可钓起" : "<#aab8b0>✘ 条件未满足")));
        if (caught && entry != null) {
            lore.add(line(" "));
            lore.add(line("<#71877a>已钓获：<#ffd166>" + entry.caughtCount() + " 条"));
            lore.add(line("<#71877a>最大体长：<#ffd166>" + String.format(Locale.ROOT, "%.1f", entry.bestLengthCm()) + " cm"));
        } else {
            lore.add(line("<#71877a>在 mlcworld 或大厅水域垂钓解锁"));
        }
        meta.lore(lore);
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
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
            Bukkit.getScheduler().runTask(com.mlc.mlc.Mlc.instance, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder
                        && FarmCommand.canOpen(player)) FarmMenu.openFishing(player);
            });
        } else if (slot == SLOT_TACKLE) {
            SeasonalFishingTackleMenu.open(player);
        } else if (slot == SLOT_RECORDS) {
            SeasonalFishRecordsMenu.open(player);
        } else if (slot == SLOT_SHOP) {
            SeasonalFishingShopMenu.open(player);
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

    private static ItemStack modelIcon(String modelKey, String name, String... loreLines) {
        ItemStack item = icon(Material.PAPER, name, loreLines);
        NamespacedKey key = NamespacedKey.fromString(modelKey);
        if (key != null) {
            ItemMeta meta = item.getItemMeta();
            meta.setItemModel(key);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack icon(Material material, String name, String... loreLines) {
        ItemStack item = ItemStack.of(material, 1);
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
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String mm) {
        return miniMessage.deserialize("<!i>" + mm);
    }
}
