package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.mlcmain.mlcworld.MlcCalendar;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropDatabase;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropDefinition;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropInstance;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.farm.quest.FarmQuestDatabase;
import com.mlc.mlc.mlcmain.mlcworld.farm.quest.FarmQuestService;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishDatabase;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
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
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * {@code /farm stats} 农场生涯成就与四季历法总览 GUI。
 */
public final class FarmStatsMenu implements Listener {
    private static final int SIZE = 27;
    private static final int SLOT_CALENDAR = 10;
    private static final int SLOT_HARVEST = 12;
    private static final int SLOT_ANGLER = 14;
    private static final int SLOT_WEALTH = 16;
    private static final int SLOT_BACK = 22;

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>农场生涯统计面板目前仅对管理员开放。"));
            return;
        }

        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.STATS.title(player, SIZE, "农场生涯 · 四季历法"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        // 1. 四季历法卡
        MlcWorldService ws = MlcWorldService.instance();
        List<String> calLore = new ArrayList<>();
        if (ws != null && ws.currentCalendar() != null) {
            MlcCalendar.CalendarSnapshot snap = ws.currentCalendar();
            int daysLeft = Math.max(0, ws.config().daysPerSeason() - snap.dayOfSeason());
            WeatherState weather = ws.currentWeather();
            calLore.add("<#aab8b0>游戏历法：<#b8ffde>" + snap.formattedGameDate());
            calLore.add("<#aab8b0>距离换季：<#ffd166>剩余 " + daysLeft + " 天");
            calLore.add("<#aab8b0>现实钟表：<#d8e3dc>" + snap.formattedRealDate() + " " + snap.formattedRealTime());
            if (weather != null) {
                calLore.add("<#aab8b0>当前天气：<#8fd6ff>" + weather.description());
            }
        } else {
            calLore.add("<#aab8b0>世界历法服务未就绪");
        }
        inv.setItem(SLOT_CALENDAR, icon(Material.PAPER, "<#b8ffde><b>四季历法与节气",
                "mlc:crops/badge_calendar", calLore.toArray(String[]::new)));

        // 2. 农场种植与设施统计
        FarmService farmService = FarmService.instance();
        CropService cropService = CropService.instance();
        FarmPlot ownPlot = farmService != null ? farmService.plotByOwner(player.getUniqueId()) : null;
        int planted = 0;
        int mature = 0;
        int sprinklers = 0;
        var world = player.getWorld();
        CropDatabase.FacilityCounts facilities = cropService == null
                ? new CropDatabase.FacilityCounts(0, 0)
                : cropService.database().facilityCounts(world.getName(),
                        farmService != null && farmService.isFarmWorld(world));
        if (cropService != null && ownPlot != null) {
            for (CropInstance c : cropService.database().all()) {
                if (c.plotIndex() == ownPlot.plotIndex()) {
                    planted++;
                    CropDefinition def = cropService.registry().get(c.cropId());
                    if (def != null && def.isMature(c.stage())) {
                        mature++;
                    }
                }
            }
            for (var sp : cropService.database().allSprinklers()) {
                if (sp.plotIndex() == ownPlot.plotIndex()) {
                    sprinklers++;
                }
            }
        }
        FarmQuestService questService = FarmQuestService.instance();
        FarmQuestDatabase.PlayerQuestStats qStats = questService != null
                ? questService.playerStats(player.getUniqueId())
                : FarmQuestDatabase.PlayerQuestStats.EMPTY;
        inv.setItem(SLOT_HARVEST, icon(Material.PAPER, "<#ffd166><b>丰收与设施统计",
                "mlc:crops/badge_harvest",
                "<#aab8b0>我的地皮编号：<#d8e3dc>" + (ownPlot != null ? "#" + ownPlot.plotIndex() : "未创建"),
                "<#aab8b0>在种作物总数：<#b8ffde>" + planted + " 株（成熟待收 <#ffd166>" + mature + "<#b8ffde>）",
                "<#aab8b0>我的地皮洒水器：<#76baff>" + sprinklers + " 台",
                "<#aab8b0>当前世界已摆放：<#76baff>洒水器 " + facilities.sprinklers()
                        + " 台 <#71877a>/ <#b8ffde>装饰 " + facilities.decorations() + " 件",
                "<#aab8b0>累计完成委托：<#ffd166>" + qStats.totalCompleted() + " 单"));

        // 3. 垂钓大师统计
        SeasonalFishingService fishService = SeasonalFishingService.instance();
        int unlocked = 0;
        int totalFishSpecies = 40;
        int totalCaught = 0;
        long serverRecordsHeld = 0;
        if (fishService != null) {
            totalFishSpecies = fishService.registry().all().size();
            Map<String, SeasonalFishDatabase.CodexEntry> codex = fishService.readOnlyCodex(player.getUniqueId());
            unlocked = codex.size();
            for (SeasonalFishDatabase.CodexEntry e : codex.values()) {
                totalCaught += e.caughtCount();
            }
            String uuidStr = player.getUniqueId().toString();
            serverRecordsHeld = fishService.allServerRecords().values().stream()
                    .filter(r -> uuidStr.equals(r.holderUuid())).count();
        }
        inv.setItem(SLOT_ANGLER, icon(Material.PAPER, "<#6ad8ff><b>季节垂钓大师生涯",
                "mlc:crops/badge_angler",
                "<#aab8b0>季节鱼图鉴：<#b8ffde>" + unlocked + " / " + totalFishSpecies,
                "<#aab8b0>累计钓获总数：<#ffd166>" + totalCaught + " 条",
                "<#aab8b0>保持全服纪录：<#ffd166>" + serverRecordsHeld + " 项",
                "<#71877a>打开 /farm fish records 查看全服殿堂"));

        // 4. 经济与赏金成就
        Economy eco = economy();
        String bal = eco != null ? String.format(Locale.ROOT, "%.1f", eco.getBalance(player)) : "N/A";
        inv.setItem(SLOT_WEALTH, icon(Material.PAPER, "<#ffd166><b>农场财富与委托赏金",
                "mlc:crops/badge_wealth",
                "<#aab8b0>当前持有水晶币：<#ffd166>" + bal,
                "<#aab8b0>委托累计赏金：<#b8ffde>" + String.format(Locale.ROOT, "%.0f", qStats.totalEarned()) + " 水晶币",
                "<#71877a>多关注每日热销作物、热销鱼与委托板！"));

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场菜单", null));
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) {
            return;
        }
        event.setCancelled(true);
        if (event.getWhoClicked() instanceof Player player && event.getRawSlot() == SLOT_BACK) {
            FarmMenu.open(player);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private static Economy economy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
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
