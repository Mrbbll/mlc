package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.mlcmain.mlcworld.MlcCalendar;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldConfig;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;
import com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.quest.FarmQuestMenu;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishCodexMenu;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingTackleMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * {@code /farm} 农场主菜单及子菜单。
 * 玩家只能通过本菜单进入或参观个人农场。
 */
public final class FarmMenu implements Listener {
    private static final int MAIN_SIZE = 27;
    private static final int SLOT_STATS = 1;
    private static final int SLOT_QUEST = 3;
    private static final int SLOT_CRAFT = 5;
    private static final int SLOT_SELL = 7;
    private static final int SLOT_HOME = 10;
    private static final int SLOT_INFO = 12;
    private static final int SLOT_SHOP = 14;
    private static final int SLOT_VISIT = 16;
    private static final int SLOT_FISH = 19;
    private static final int SLOT_GUIDE = 20;
    private static final int SLOT_PRIVACY = 21;
    private static final int SLOT_MEMBERS = 23;
    private static final int SLOT_TACKLE = 25;
    private static final int SLOT_CLOSE = 22;

    private static final int LIST_SIZE = 54;
    private static final int LIST_PAGE_ITEMS = 28;
    private static final int LIST_BACK = 45;
    private static final int LIST_PREV = 48;
    private static final int LIST_PAGE_INFO = 49;
    private static final int LIST_NEXT = 50;

    private enum PageType {
        MAIN,
        VISIT,
        MEMBERS
    }

    private static final class Holder implements InventoryHolder {
        private final PageType pageType;
        private final int page;
        private final List<UUID> slotTargets;
        private Inventory inventory;

        private Holder(PageType pageType, int page, List<UUID> slotTargets) {
            this.pageType = pageType;
            this.page = page;
            this.slotTargets = slotTargets;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>个人农场菜单目前仅对管理员开放。"));
            return;
        }
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled()) {
            player.sendMessage(line("<#ffb4a8>个人农场系统当前未启用。"));
            return;
        }

        Holder holder = new Holder(PageType.MAIN, 0, List.of());
        Inventory inv = Bukkit.createInventory(holder, MAIN_SIZE, line("<#b8ffde>个人农场菜单"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < MAIN_SIZE; i++) {
            inv.setItem(i, border);
        }

        FarmPlot ownPlot = service.plotByOwner(player.getUniqueId());
        if (ownPlot == null) {
            inv.setItem(SLOT_HOME, modelIcon("mlc:crops/farm_icon_home",
                    "<#b8ffde>创建并进入我的农场",
                    "<#aab8b0>你尚未拥有个人农场",
                    "<#aab8b0>点击后将自动分配 <#ffd166>" + service.grid().plotSize() + "x" + service.grid().plotSize() + " <#aab8b0>地皮",
                    "<#aab8b0>若存在初始模板将自动粘贴",
                    "",
                    "<#ffd166>点击进入"));
        } else {
            inv.setItem(SLOT_HOME, modelIcon("mlc:crops/farm_icon_home",
                    "<#b8ffde>进入我的农场",
                    "<#aab8b0>地皮编号 <#ffd166>#" + ownPlot.plotIndex(),
                    "<#aab8b0>当前状态 <#d8e3dc>" + (ownPlot.allowVisit() ? "开放参观" : "仅协作好友"),
                    "<#aab8b0>协作人数 <#ffd166>" + service.membersOf(ownPlot).size(),
                    "",
                    "<#ffd166>点击进入"));
        }

        inv.setItem(SLOT_STATS, modelIcon("mlc:crops/badge_calendar",
                "<#b8ffde><b>农场生涯统计与历法",
                "<#aab8b0>查看四季节气、种植进度、垂钓图鉴与财富总览",
                "",
                "<#ffd166>点击查看统计"));

        ItemStack questIcon = icon(Material.PAPER,
                "<#ffd166><b>每日季节委托板",
                "<#aab8b0>每日刷新 3 份高额赏金的当季作物/渔获订单",
                "<#aab8b0>交付后即时通过 Vault 经济领取报酬",
                "",
                "<#ffd166>点击查看今日委托");
        ItemMeta qMeta = questIcon.getItemMeta();
        qMeta.setItemModel(org.bukkit.NamespacedKey.fromString("mlc:crops/farm_quest_badge"));
        questIcon.setItemMeta(qMeta);
        inv.setItem(SLOT_QUEST, questIcon);

        inv.setItem(SLOT_CRAFT, modelIcon("mlc:crops/farm_icon_craft",
                "<#ffd166><b>农场手工作坊",
                "<#aab8b0>将作物与季节鱼加工成果酱、果酒、熏鱼与花蜜",
                "<#aab8b0>出货箱收购价值最高翻倍（×2.0）",
                "",
                "<#ffd166>点击打开工坊"));

        inv.setItem(SLOT_SELL, modelIcon("mlc:crops/shipping_bin_icon",
                "<#ffd166><b>农场出货箱 · 今日行情",
                "<#aab8b0>一键出售收获的作物与当季渔获",
                "<#71877a>实时查看今日热销与滞销清单",
                "",
                "<#ffd166>点击打开出货箱"));

        inv.setItem(SLOT_INFO, buildInfoIcon(service, ownPlot));

        inv.setItem(SLOT_SHOP, modelIcon("mlc:crops/farm_icon_shop",
                "<#ffd166>时令种子与设施商店",
                "<#aab8b0>购买当季种子、肥料、洒水器与农具",
                "<#aab8b0>内置入口可直达农具升级工坊与出货箱",
                "",
                "<#ffd166>点击打开商店"));

        inv.setItem(SLOT_VISIT, modelIcon("mlc:crops/farm_icon_visit",
                "<#b8ffde>参观其他农场",
                "<#aab8b0>浏览开放参观或邀请你协作的农场",
                "",
                "<#ffd166>点击打开列表"));

        inv.setItem(SLOT_FISH, modelIcon("mlc:crops/farm_icon_codex",
                "<#6ad8ff>季节垂钓图鉴",
                "<#aab8b0>查看春夏秋冬 40 种独立季节鱼类",
                "<#aab8b0>追踪解锁进度、出没时段与最大体长",
                "",
                "<#ffd166>点击打开图鉴"));

        inv.setItem(SLOT_GUIDE, modelIcon("mlc:crops/farm_guide_book",
                "<#b8ffde><b>农场百科指南",
                "<#aab8b0>种植：/farm shop 买种子、肥料与洒水器",
                "<#aab8b0>稻草人周围 9×9 格收获时有 <#ffd166>15% <#aab8b0>概率多得 1 个，不叠加",
                "<#aab8b0>升级：/farm upgrade 升级铜/金/秘银锄与水壶",
                "<#aab8b0>加工：/farm craft 酿酒、果酱、熏鱼与花蜜",
                "<#aab8b0>垂钓：/farm fish tackle 装配鱼竿/漂/钩/饵",
                "<#71877a>完成每日全部 3 单委托可获全勤黄金礼盒！"));

        if (ownPlot != null) {
            boolean open = ownPlot.allowVisit();
            inv.setItem(SLOT_PRIVACY, modelIcon(
                    open ? "mlc:crops/farm_icon_privacy_open" : "mlc:crops/farm_icon_privacy_closed",
                    open ? "<#b8ffde>参观权限：开放" : "<#ffb4a8>参观权限：关闭",
                    "<#aab8b0>陌生人" + (open ? "<#b8ffde>可以" : "<#ffb4a8>不可以") + "<#aab8b0>参观你的农场",
                    "<#aab8b0>协作好友始终可以进入",
                    "",
                    "<#ffd166>点击切换"));
        } else {
            inv.setItem(SLOT_PRIVACY, modelIcon("mlc:crops/farm_icon_privacy_closed",
                    "<#71877a>参观权限（未创建农场）",
                    "<#aab8b0>请先创建并进入你的农场"));
        }

        int memberCount = ownPlot == null ? 0 : service.membersOf(ownPlot).size();
        inv.setItem(SLOT_MEMBERS, modelIcon("mlc:crops/farm_icon_friends",
                "<#b8ffde>协作好友列表",
                "<#aab8b0>当前协作人数 <#ffd166>" + memberCount,
                "<#71877a>添加好友：/farm trust <玩家>",
                "",
                "<#ffd166>点击查看与管理"));

        inv.setItem(SLOT_TACKLE, modelIcon("mlc:crops/farm_icon_tackle",
                "<#6ad8ff>钓具装配与商店",
                "<#aab8b0>自由搭配鱼竿、鱼漂、鱼钩与鱼饵",
                "<#aab8b0>一键跳转钓具商店选购装备",
                "",
                "<#ffd166>点击打开钓具台"));

        inv.setItem(SLOT_CLOSE, icon(Material.BARRIER, "<#ffb4a8>关闭菜单"));
        player.openInventory(inv);
    }

    private static void openVisitList(Player player, int page) {
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled()) {
            player.closeInventory();
            return;
        }
        List<FarmPlot> visible = new ArrayList<>();
        for (FarmPlot plot : service.database().allPlots()) {
            if (service.canVisit(player, plot)) {
                visible.add(plot);
            }
        }
        int totalPages = Math.max(1, (visible.size() + LIST_PAGE_ITEMS - 1) / LIST_PAGE_ITEMS);
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        int start = safePage * LIST_PAGE_ITEMS;
        int end = Math.min(visible.size(), start + LIST_PAGE_ITEMS);

        List<UUID> targets = new ArrayList<>();
        for (int i = 0; i < LIST_SIZE; i++) {
            targets.add(null);
        }
        Holder holder = new Holder(PageType.VISIT, safePage, targets);
        Inventory inv = Bukkit.createInventory(holder, LIST_SIZE, line("<#b8ffde>参观农场列表"));
        holder.inventory = inv;
        fillListFrame(inv, safePage, totalPages);

        if (visible.isEmpty()) {
            inv.setItem(22, icon(Material.BARRIER, "<#aab8b0>暂无可参观的农场"));
        } else {
            int slotIndex = 0;
            for (int i = start; i < end; i++) {
                FarmPlot plot = visible.get(i);
                int slot = storageSlotAt(slotIndex++);
                targets.set(slot, plot.ownerUuid());
                boolean isOwn = plot.ownerUuid().equals(player.getUniqueId());
                boolean isMember = service.isMember(plot, player.getUniqueId());
                String roleTag = isOwn ? "<#ffd166>（我的农场）" : (isMember ? "<#b8ffde>（协作好友）" : "<#aab8b0>（开放参观）");
                inv.setItem(slot, headIcon(
                        plot.ownerUuid(),
                        plot.ownerName(),
                        "<#b8ffde>" + miniMessage.escapeTags(plot.ownerName()) + " 的农场 " + roleTag,
                        "<#aab8b0>地皮编号 <#ffd166>#" + plot.plotIndex(),
                        "<#aab8b0>协作人数 <#ffd166>" + service.membersOf(plot).size(),
                        "",
                        "<#ffd166>点击进入参观"
                ));
            }
        }
        player.openInventory(inv);
    }

    private static void openMembersList(Player player, int page) {
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled()) {
            player.closeInventory();
            return;
        }
        FarmPlot ownPlot = service.plotByOwner(player.getUniqueId());
        if (ownPlot == null) {
            player.sendMessage(line("<#ffd166>请先在菜单中创建你的农场。"));
            return;
        }
        List<Map.Entry<UUID, String>> entries = new ArrayList<>(service.membersOf(ownPlot).entrySet());
        int totalPages = Math.max(1, (entries.size() + LIST_PAGE_ITEMS - 1) / LIST_PAGE_ITEMS);
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        int start = safePage * LIST_PAGE_ITEMS;
        int end = Math.min(entries.size(), start + LIST_PAGE_ITEMS);

        List<UUID> targets = new ArrayList<>();
        for (int i = 0; i < LIST_SIZE; i++) {
            targets.add(null);
        }
        Holder holder = new Holder(PageType.MEMBERS, safePage, targets);
        Inventory inv = Bukkit.createInventory(holder, LIST_SIZE, line("<#b8ffde>农场协作好友"));
        holder.inventory = inv;
        fillListFrame(inv, safePage, totalPages);

        if (entries.isEmpty()) {
            inv.setItem(22, icon(Material.PAPER,
                    "<#aab8b0>暂无协作好友",
                    "<#71877a>使用 /farm trust <玩家> 添加"));
        } else {
            int slotIndex = 0;
            for (int i = start; i < end; i++) {
                Map.Entry<UUID, String> entry = entries.get(i);
                int slot = storageSlotAt(slotIndex++);
                targets.set(slot, entry.getKey());
                inv.setItem(slot, headIcon(
                        entry.getKey(),
                        entry.getValue(),
                        "<#b8ffde>" + miniMessage.escapeTags(entry.getValue()),
                        "<#aab8b0>可在你的地皮中使用农场工具",
                        "",
                        "<#ffb4a8>点击移除协作权限"
                ));
            }
        }
        player.openInventory(inv);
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
        if (!FarmCommand.canOpen(player)) {
            player.closeInventory();
            player.sendMessage(line("<#ffb4a8>个人农场菜单目前仅对管理员开放。"));
            return;
        }
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled()) {
            player.closeInventory();
            return;
        }

        int slot = event.getRawSlot();
        switch (holder.pageType) {
            case MAIN -> handleMainClick(player, service, slot);
            case VISIT -> handleVisitClick(player, service, holder, slot);
            case MEMBERS -> handleMembersClick(player, service, holder, slot);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private void handleMainClick(Player player, FarmService service, int slot) {
        switch (slot) {
            case SLOT_HOME -> {
                player.closeInventory();
                service.teleportHome(player);
            }
            case SLOT_STATS -> FarmStatsMenu.open(player);
            case SLOT_QUEST -> FarmQuestMenu.open(player);
            case SLOT_CRAFT -> FarmArtisanMenu.open(player);
            case SLOT_SELL -> FarmSellMenu.open(player);
            case SLOT_SHOP -> FarmShopMenu.open(player);
            case SLOT_FISH -> SeasonalFishCodexMenu.open(player);
            case SLOT_TACKLE -> SeasonalFishingTackleMenu.open(player);
            case SLOT_VISIT -> openVisitList(player, 0);
            case SLOT_PRIVACY -> {
                FarmPlot ownPlot = service.plotByOwner(player.getUniqueId());
                if (ownPlot == null) {
                    player.sendMessage(line("<#ffd166>请先创建并进入你的农场。"));
                    return;
                }
                try {
                    boolean next = !ownPlot.allowVisit();
                    service.database().setAllowVisit(ownPlot.plotIndex(), next);
                    player.sendMessage(line(next
                            ? "<#b8ffde>已开放陌生人参观你的农场。"
                            : "<#ffd166>已关闭陌生人参观（协作好友仍可进入）。"));
                    open(player);
                } catch (SQLException e) {
                    player.sendMessage(line("<#ffb4a8>切换参观权限失败，请查看控制台。"));
                }
            }
            case SLOT_MEMBERS -> openMembersList(player, 0);
            case SLOT_CLOSE -> player.closeInventory();
            default -> {
            }
        }
    }

    private void handleVisitClick(Player player, FarmService service, Holder holder, int slot) {
        if (slot == LIST_BACK) {
            open(player);
            return;
        }
        if (slot == LIST_PREV && holder.page > 0) {
            openVisitList(player, holder.page - 1);
            return;
        }
        if (slot == LIST_NEXT) {
            openVisitList(player, holder.page + 1);
            return;
        }
        if (slot >= 0 && slot < holder.slotTargets.size()) {
            UUID targetOwner = holder.slotTargets.get(slot);
            if (targetOwner == null) {
                return;
            }
            FarmPlot plot = service.plotByOwner(targetOwner);
            if (plot == null) {
                player.sendMessage(line("<#ffb4a8>目标农场不存在。"));
                openVisitList(player, holder.page);
                return;
            }
            player.closeInventory();
            service.teleportToVisit(player, plot);
        }
    }

    private void handleMembersClick(Player player, FarmService service, Holder holder, int slot) {
        if (slot == LIST_BACK) {
            open(player);
            return;
        }
        if (slot == LIST_PREV && holder.page > 0) {
            openMembersList(player, holder.page - 1);
            return;
        }
        if (slot == LIST_NEXT) {
            openMembersList(player, holder.page + 1);
            return;
        }
        if (slot >= 0 && slot < holder.slotTargets.size()) {
            UUID memberUuid = holder.slotTargets.get(slot);
            if (memberUuid == null) {
                return;
            }
            FarmPlot ownPlot = service.plotByOwner(player.getUniqueId());
            if (ownPlot == null) {
                open(player);
                return;
            }
            try {
                service.database().removeMember(ownPlot.plotIndex(), memberUuid);
                player.sendMessage(line("<#b8ffde>已移除该协作好友。"));
                openMembersList(player, holder.page);
            } catch (SQLException e) {
                player.sendMessage(line("<#ffb4a8>移除协作好友失败，请查看控制台。"));
            }
        }
    }

    private static ItemStack buildInfoIcon(FarmService service, FarmPlot ownPlot) {
        MlcWorldService worldService = MlcWorldService.instance();
        List<String> lore = new ArrayList<>();
        if (worldService != null) {
            MlcCalendar.CalendarSnapshot cal = worldService.currentCalendar();
            MlcWorldConfig cfg = worldService.config();
            WeatherState weather = worldService.currentWeather();
            if (cal != null) {
                lore.add("<#aab8b0>游戏历法 <#b8ffde>" + cal.formattedGameDate());
                lore.add("<#aab8b0>现实时间 <#d8e3dc>" + cal.formattedRealDate() + " " + cal.formattedRealTime());
            }
            if (cfg != null && cfg.weatherEnabled()) {
                String temp = weather.temperatureC() != null
                        ? String.format(Locale.ROOT, "%.1f°C", weather.temperatureC())
                        : "N/A";
                lore.add("<#aab8b0>现实天气 <#d8e3dc>" + weather.description() + " (" + temp + ")");
            }
        }
        if (ownPlot != null) {
            FarmGrid.PlotBounds bounds = service.boundsOf(ownPlot);
            lore.add("");
            lore.add("<#aab8b0>地皮中心 <#ffd166>(" + bounds.centerX() + ", " + bounds.centerZ() + ")");
            lore.add("<#aab8b0>地皮尺寸 <#d8e3dc>" + service.grid().plotSize() + "x" + service.grid().plotSize());
            lore.add("<#aab8b0>默认模式 <#d8e3dc>冒险模式（使用农场工具）");
        }
        String weatherModel = "mlc:crops/weather_clear";
        if (worldService != null && worldService.currentWeather() != null) {
            weatherModel = switch (worldService.currentWeather().condition()) {
                case THUNDER -> "mlc:crops/weather_storm";
                case RAIN -> "mlc:crops/weather_rain";
                case CLEAR -> "mlc:crops/weather_clear";
            };
        }
        return modelIcon(weatherModel, "<#ffd166>农场与世界信息", lore.toArray(String[]::new));
    }

    private static void fillListFrame(Inventory inv, int page, int totalPages) {
        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < LIST_SIZE; i++) {
            if (!isListSlot(i)) {
                inv.setItem(i, border);
            }
        }
        inv.setItem(LIST_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场菜单"));
        if (page > 0) {
            inv.setItem(LIST_PREV, icon(Material.PAPER, "<#b8ffde>上一页"));
        }
        inv.setItem(LIST_PAGE_INFO, icon(Material.BOOK,
                "<#ffd166>第 " + (page + 1) + " / " + totalPages + " 页"));
        if (page + 1 < totalPages) {
            inv.setItem(LIST_NEXT, icon(Material.PAPER, "<#b8ffde>下一页"));
        }
    }

    private static boolean isListSlot(int slot) {
        return slot >= 9 && slot < 45 && slot % 9 != 0 && slot % 9 != 8;
    }

    private static int storageSlotAt(int index) {
        int row = index / 7;
        int col = index % 7;
        return (row + 1) * 9 + col + 1;
    }

    private static Component line(String text) {
        return miniMessage.deserialize("<!i>" + text);
    }

    private static ItemStack modelIcon(String modelKey, String name, String... lore) {
        ItemStack item = icon(Material.PAPER, name, lore);
        org.bukkit.NamespacedKey key = org.bukkit.NamespacedKey.fromString(modelKey);
        if (key != null) {
            ItemMeta meta = item.getItemMeta();
            meta.setItemModel(key);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name));
        if (lore.length > 0) {
            meta.lore(Arrays.stream(lore).map(FarmMenu::line).toList());
        }
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack headIcon(UUID uuid, String name, String displayName, String... lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        meta.setOwningPlayer(Bukkit.getOfflinePlayer(uuid));
        meta.displayName(line(displayName));
        if (lore.length > 0) {
            meta.lore(Arrays.stream(lore).map(FarmMenu::line).toList());
        }
        item.setItemMeta(meta);
        return item;
    }
}
