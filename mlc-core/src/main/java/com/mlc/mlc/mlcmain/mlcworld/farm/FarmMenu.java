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
import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.mlcworld.farm.quest.FarmQuestService;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingShopMenu;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerQuitEvent;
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
    private static final int MAIN_SIZE = 45;
    private static final int SLOT_QUEST = 2, SLOT_HOME = 4, SLOT_SELL = 6, SLOT_CLOSE = 8;
    private static final int SLOT_SHOP = 19, SLOT_UPGRADE = 21, SLOT_CRAFT = 23, SLOT_FISH = 25;
    private static final int SLOT_STATS = 36, SLOT_SOCIAL = 39, SLOT_GUIDE = 42;
    private static final int BACK = 18, LEFT = 11, CENTER = 13, RIGHT = 15;
    private static final java.util.Set<UUID> missingPack = new java.util.HashSet<>();

    private static final int LIST_SIZE = 54;
    private static final int LIST_PAGE_ITEMS = 28;
    private static final int LIST_BACK = 45;
    private static final int LIST_PREV = 48;
    private static final int LIST_PAGE_INFO = 49;
    private static final int LIST_NEXT = 50;

    private enum PageType {
        MAIN, FISHING, SOCIAL, GUIDE,
        VISIT,
        MEMBERS
    }

    private static final class Holder implements InventoryHolder {
        private final PageType pageType;
        private final int page;
        private final List<UUID> slotTargets;
        private final UUID viewer;
        private Inventory inventory;

        private Holder(Player player, PageType pageType, int page, List<UUID> slotTargets) {
            viewer = player.getUniqueId();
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

        FarmQuestService quests = FarmQuestService.instance();
        boolean ready = false;
        if (quests != null) {
            var done = quests.completedToday(player.getUniqueId());
            ready = quests.todayQuests().stream().anyMatch(q -> !done.contains(q.slotIndex())
                    && quests.countPlayerHolding(player, q) >= q.requiredAmount());
        }
        Inventory inv = create(player, PageType.MAIN, "我的农场", ready ? FarmMenuSkin.READY : FarmMenuSkin.HOME);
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

        inv.setItem(SLOT_QUEST, modelIcon("mlc:crops/farm_quest_badge",
                "<#ffd166>每日委托", ready ? "<#b8ffde>材料已备齐，有委托可交付" : "<#aab8b0>查看今天的作物与渔获订单",
                "<#ffd166>点击查看委托"));

        inv.setItem(SLOT_CRAFT, modelIcon("mlc:crops/farm_icon_craft",
                "<#ffd166><b>农场手工作坊",
                "<#aab8b0>机器蓝图、调料、动物和圈舍",
                "<#aab8b0>散养、圈养与每日喂食 · /farm ranch",
                "",
                "<#ffd166>点击打开工坊"));

        inv.setItem(SLOT_SELL, modelIcon("mlc:crops/shipping_bin_icon",
                "<#ffd166><b>农场出货箱 · 今日行情",
                "<#aab8b0>一键出售收获的作物与当季渔获",
                "<#71877a>实时查看今日热销与滞销清单",
                "",
                "<#ffd166>点击打开出货箱"));

        inv.setItem(SLOT_UPGRADE, modelIcon("mlc:crops/farm_icon_upgrade",
                "<#ffd166>农具升级", "<#aab8b0>放入锄头或水壶，查看升级费用"));

        inv.setItem(SLOT_SHOP, modelIcon("mlc:crops/farm_icon_shop",
                "<#ffd166>时令种子与设施商店",
                "<#aab8b0>购买种子与农具，查看堆肥配方",
                "<#aab8b0>内置入口可直达农具升级工坊与出货箱",
                "",
                "<#ffd166>点击打开商店"));

        inv.setItem(SLOT_FISH, modelIcon("mlc:crops/farm_icon_tackle", "<#b8ffde>农场垂钓",
                "<#aab8b0>鱼类图鉴、钓具改装与商店"));
        inv.setItem(SLOT_SOCIAL, modelIcon("mlc:crops/farm_icon_friends", "<#b8ffde>农场社交",
                "<#aab8b0>参观农场、管理好友和参观权限"));
        inv.setItem(SLOT_GUIDE, modelIcon("mlc:crops/farm_guide_book", "<#b8ffde>农场指南",
                "<#aab8b0>种植、体力、设施、垂钓与世界信息"));
        inv.setItem(SLOT_CLOSE, modelIcon("mlc:crops/farm_icon_close", "<#ffb4a8>关闭菜单"));
        player.openInventory(inv);
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent event) {
        if (!event.getID().equals(com.mlc.mlc.mlcmain.respacksender.packsender.PACK_ID)) return;
        UUID id = event.getPlayer().getUniqueId();
        if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) missingPack.remove(id);
        else missingPack.add(id);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        missingPack.remove(event.getPlayer().getUniqueId());
    }

    static boolean missingPack(Player player) {
        return missingPack.contains(player.getUniqueId());
    }

    private static Inventory create(Player player, PageType type, String name, FarmMenuSkin skin) {
        var world = MlcWorldService.instance();
        var cal = world == null ? null : world.currentCalendar();
        String header = name;
        if (cal != null) header += "   " + cal.season().displayName() + " 第" + cal.dayOfSeason() + "日";
        if (world != null && world.currentWeather() != null) {
            header += switch (world.currentWeather().condition()) {
                case CLEAR -> " 晴";
                case RAIN -> " 雨";
                case THUNDER -> " 雷雨";
            };
        }
        int size = type == PageType.MAIN ? MAIN_SIZE : 27;
        Component title = skin.title(player, size, header);
        Holder holder = new Holder(player, type, 0, List.of());
        Inventory inv = Bukkit.createInventory(holder, size, title);
        holder.inventory = inv;
        if (type != PageType.MAIN) inv.setItem(BACK, modelIcon("mlc:crops/farm_icon_back", "<#b8ffde>返回农场菜单"));
        return inv;
    }

    public static void openFishing(Player player) {
        if (!FarmCommand.canOpen(player) || FarmService.instance() == null || !FarmService.instance().isEnabled()) return;
        Inventory inv = create(player, PageType.FISHING, "农场垂钓", FarmMenuSkin.FISHING);
        inv.setItem(LEFT, modelIcon("mlc:crops/farm_icon_codex", "<#b8ffde>季节鱼图鉴", "<#aab8b0>查看出没时段和最大体长"));
        inv.setItem(CENTER, modelIcon("mlc:crops/farm_icon_tackle", "<#b8ffde>钓具改装", "<#aab8b0>也可手持季节鱼竿潜行右键"));
        inv.setItem(RIGHT, modelIcon("mlc:crops/farm_icon_shop", "<#ffd166>钓具商店", "<#aab8b0>选购鱼竿、鱼漂、鱼钩和鱼饵"));
        player.openInventory(inv);
    }

    private static void openSocial(Player player, FarmService service) {
        Inventory inv = create(player, PageType.SOCIAL, "农场社交", FarmMenuSkin.SOCIAL);
        FarmPlot ownPlot = service.plotByOwner(player.getUniqueId());
        inv.setItem(LEFT, modelIcon("mlc:crops/farm_icon_visit",
                "<#b8ffde>参观其他农场",
                "<#aab8b0>浏览开放参观或邀请你协作的农场",
                "",
                "<#ffd166>点击打开列表"));

        if (ownPlot != null) {
            boolean open = ownPlot.allowVisit();
            inv.setItem(RIGHT, modelIcon(
                    open ? "mlc:crops/farm_icon_privacy_open" : "mlc:crops/farm_icon_privacy_closed",
                    open ? "<#b8ffde>参观权限：开放" : "<#ffb4a8>参观权限：关闭",
                    "<#aab8b0>陌生人" + (open ? "<#b8ffde>可以" : "<#ffb4a8>不可以") + "<#aab8b0>参观你的农场",
                    "<#aab8b0>协作好友始终可以进入",
                    "",
                    "<#ffd166>点击切换"));
        } else {
            inv.setItem(RIGHT, modelIcon("mlc:crops/farm_icon_privacy_closed",
                    "<#71877a>参观权限（未创建农场）",
                    "<#aab8b0>请先创建并进入你的农场"));
        }

        int memberCount = ownPlot == null ? 0 : service.membersOf(ownPlot).size();
        inv.setItem(CENTER, modelIcon("mlc:crops/farm_icon_friends",
                "<#b8ffde>协作好友列表",
                "<#aab8b0>当前协作人数 <#ffd166>" + memberCount,
                "<#71877a>添加好友：/farm trust <玩家>",
                "",
                "<#ffd166>点击查看与管理"));

        player.openInventory(inv);
    }

    private static void openGuide(Player player, FarmService service) {
        Inventory inv = create(player, PageType.GUIDE, "农场指南", FarmMenuSkin.GUIDE);
        var cfg = service.config().stamina();
        inv.setItem(10, modelIcon("mlc:crops/badge_harvest", "<#b8ffde>种植入门",
                "<#d8e3dc>用农场锄头左键或右键开垦，右键播种。",
                "<#d8e3dc>每日浇水，成熟后右键采收。",
                "<#ffd166>持锄潜行点击会铲除作物或还原空耕地。"));
        inv.setItem(12, modelIcon("mlc:crops/farm_hoe", "<#b8ffde>体力与恢复",
                cfg.enabled() ? "<#d8e3dc>上限 " + cfg.maximum() + " 点，停手 " + Math.max(1, cfg.delaySeconds())
                        + " 秒后每秒恢复 " + cfg.perSecond() + " 点。" : "<#71877a>当前未启用体力消耗",
                "<#d8e3dc>锄头 " + cfg.till() + " · 播种 " + cfg.plant() + " · 浇水 " + cfg.water() + " · 采收 " + cfg.harvest(),
                "<#d8e3dc>洒水器 " + cfg.sprinkler() + " · 抛竿 " + cfg.cast() + " · 范围操作只扣一次"));
        inv.setItem(14, modelIcon("mlc:crops/sprinkler_gold", "<#b8ffde>农具与设施",
                "<#d8e3dc>农具升级可扩大作用范围。",
                "<#d8e3dc>右键放置洒水器，持锄潜行左键或右键收回。",
                "<#d8e3dc>稻草人周围 9×9 格有 15% 概率额外收获，不叠加。"));
        inv.setItem(16, modelIcon("mlc:crops/badge_angler", "<#b8ffde>钓鱼入门",
                "<#d8e3dc>查看季节鱼图鉴，按出没时段垂钓。",
                "<#d8e3dc>手持季节鱼竿潜行右键装配钓具。",
                "<#d8e3dc>朝水面右键抛竿，浮漂下沉后右键收竿。"));
        inv.setItem(26, buildInfoIcon(service, service.plotByOwner(player.getUniqueId())));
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
        Holder holder = new Holder(player, PageType.VISIT, safePage, targets);
        Inventory inv = Bukkit.createInventory(holder, LIST_SIZE, FarmMenuSkin.VISIT.title(player, LIST_SIZE, "参观农场列表  " + (safePage + 1) + "/" + totalPages));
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
                inv.setItem(slot, modelIcon(isOwn ? "mlc:crops/farm_icon_home" : isMember ? "mlc:crops/farm_icon_friends" : "mlc:crops/farm_icon_visit",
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
        Holder holder = new Holder(player, PageType.MEMBERS, safePage, targets);
        Inventory inv = Bukkit.createInventory(holder, LIST_SIZE, FarmMenuSkin.MEMBERS.title(player, LIST_SIZE, "农场协作好友  " + (safePage + 1) + "/" + totalPages));
        holder.inventory = inv;
        fillListFrame(inv, safePage, totalPages);

        if (entries.isEmpty()) {
            inv.setItem(22, modelIcon("mlc:crops/farm_icon_empty",
                    "<#aab8b0>暂无协作好友",
                    "<#71877a>使用 /farm trust <玩家> 添加"));
        } else {
            int slotIndex = 0;
            for (int i = start; i < end; i++) {
                Map.Entry<UUID, String> entry = entries.get(i);
                int slot = storageSlotAt(slotIndex++);
                targets.set(slot, entry.getKey());
                inv.setItem(slot, modelIcon("mlc:crops/farm_icon_member",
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

        if (!holder.viewer.equals(player.getUniqueId()) ||
                (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT)) return;
        int slot = switch (holder.pageType) {
            case MAIN -> homeButton(event.getRawSlot());
            case FISHING, SOCIAL -> switch (event.getRawSlot()) {
                case LEFT + 9, CENTER + 9, RIGHT + 9 -> event.getRawSlot() - 9;
                default -> event.getRawSlot();
            };
            default -> event.getRawSlot();
        };
        Bukkit.getScheduler().runTask(Mlc.instance, () -> {
            if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder() != holder
                    || FarmService.instance() != service || !service.isEnabled() || !FarmCommand.canOpen(player)) return;
            switch (holder.pageType) {
                case MAIN -> handleMainClick(player, service, slot);
                case VISIT -> handleVisitClick(player, service, holder, slot);
                case MEMBERS -> handleMembersClick(player, service, holder, slot);
                case SOCIAL -> handleSocialClick(player, service, slot);
                case GUIDE -> { if (slot == BACK) open(player); }
                case FISHING -> {
                    switch (slot) {
                        case BACK -> open(player);
                        case LEFT -> SeasonalFishCodexMenu.open(player);
                        case CENTER -> SeasonalFishingTackleMenu.open(player);
                        case RIGHT -> SeasonalFishingShopMenu.open(player);
                    }
                }
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    // The printed captions occupy the row below the icon, or the two slots to its right.
    static int homeButton(int raw) {
        return switch (raw) {
            case SLOT_HOME + 9, SLOT_QUEST + 9, SLOT_SELL + 9,
                    SLOT_SHOP + 9, SLOT_UPGRADE + 9, SLOT_CRAFT + 9, SLOT_FISH + 9 -> raw - 9;
            case 37, 38 -> SLOT_STATS;
            case 40, 41 -> SLOT_SOCIAL;
            case 43, 44 -> SLOT_GUIDE;
            default -> raw;
        };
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
            case SLOT_FISH -> openFishing(player);
            case SLOT_UPGRADE -> FarmToolUpgradeMenu.openFromFarm(player);
            case SLOT_SOCIAL -> openSocial(player, service);
            case SLOT_GUIDE -> openGuide(player, service);
            case SLOT_CLOSE -> player.closeInventory();
        }
    }

    private void handleSocialClick(Player player, FarmService service, int slot) {
        switch (slot) {
            case BACK -> open(player);
            case LEFT -> openVisitList(player, 0);
            case RIGHT -> {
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
                    openSocial(player, service);
                } catch (SQLException e) {
                    player.sendMessage(line("<#ffb4a8>切换参观权限失败，请查看控制台。"));
                }
            }
            case CENTER -> openMembersList(player, 0);
            default -> {
            }
        }
    }

    private void handleVisitClick(Player player, FarmService service, Holder holder, int slot) {
        if (slot == LIST_BACK) {
            openSocial(player, service);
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
            openSocial(player, service);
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
        inv.setItem(LIST_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场社交"));
        if (page > 0) {
            inv.setItem(LIST_PREV, modelIcon("mlc:crops/farm_icon_prev", "<#b8ffde>上一页"));
        }
        inv.setItem(LIST_PAGE_INFO, icon(Material.BOOK,
                "<#ffd166>第 " + (page + 1) + " / " + totalPages + " 页"));
        if (page + 1 < totalPages) {
            inv.setItem(LIST_NEXT, modelIcon("mlc:crops/farm_icon_next", "<#b8ffde>下一页"));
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
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }
}
