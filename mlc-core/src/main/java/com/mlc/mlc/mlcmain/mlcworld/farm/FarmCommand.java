package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropDefinition;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropItemFactory;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmToolTier;
import com.mlc.mlc.mlcmain.mlcworld.farm.quest.FarmQuestMenu;
import com.mlc.mlc.mlcmain.mlcworld.fishing.FishingGearConfig;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishCodexMenu;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishDefinition;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishRecordsMenu;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingShopMenu;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingTackleMenu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /farm} 个人地皮农场命令。
 */
public final class FarmCommand implements CommandExecutor, TabCompleter {

    private static final List<String> ADMIN = List.of("give", "grow", "preview", "repaste");

    public static boolean canOpen(CommandSender sender) {
        FarmService service = FarmService.instance();
        return sender.isOp() || (service != null && !service.config().requireOpForMenu());
    }

    static boolean allowed(boolean op, String[] args) {
        if (op || args.length == 0) return true;
        String sub = args[0].toLowerCase(Locale.ROOT);
        return !ADMIN.contains(sub) && !(sub.equals("fish") && args.length > 1
                && ("give".equalsIgnoreCase(args[1]) || "gear".equalsIgnoreCase(args[1])));
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!canOpen(sender) || !allowed(sender.isOp(), args)) {
            sender.sendMessage(Component.text("该农场操作目前仅对管理员开放。", NamedTextColor.RED));
            return true;
        }
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled()) {
            sender.sendMessage(Component.text("个人农场系统当前未启用。", NamedTextColor.RED));
            return true;
        }

        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开农场菜单。", NamedTextColor.RED));
                return true;
            }
            FarmMenu.open(player);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        return switch (sub) {
            case "visit" -> {
                sender.sendMessage(Component.text("不允许通过指令直接进入农场，请使用 /farm 打开菜单进入。", NamedTextColor.YELLOW));
                yield true;
            }
            case "menu" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开农场菜单。", NamedTextColor.RED));
                    yield true;
                }
                FarmMenu.open(player);
                yield true;
            }
            case "shop" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开种子商店。", NamedTextColor.RED));
                    yield true;
                }
                FarmShopMenu.open(player);
                yield true;
            }
            case "sell" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开出售菜单。", NamedTextColor.RED));
                    yield true;
                }
                FarmSellMenu.open(player);
                yield true;
            }
            case "upgrade" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开农具升级工坊。", NamedTextColor.RED));
                    yield true;
                }
                FarmToolUpgradeMenu.open(player);
                yield true;
            }
            case "quest" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开每日季节委托板。", NamedTextColor.RED));
                    yield true;
                }
                FarmQuestMenu.open(player);
                yield true;
            }
            case "stats" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开农场生涯统计。", NamedTextColor.RED));
                    yield true;
                }
                FarmStatsMenu.open(player);
                yield true;
            }
            case "craft", "ranch" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开农场手工作坊。", NamedTextColor.RED));
                    yield true;
                }
                FarmArtisanMenu.open(player);
                yield true;
            }
            case "trust", "invite", "add" -> handleTrust(sender, service, args);
            case "untrust", "remove", "kick" -> handleUntrust(sender, service, args);
            case "members", "list" -> handleMembers(sender, service);
            case "privacy" -> handlePrivacy(sender, service, args);
            case "info" -> handleInfo(sender, service);
            case "repaste" -> handleRepaste(sender, service, args);
            case "give" -> handleGive(sender, args);
            case "grow" -> handleGrow(sender, args);
            case "preview" -> handlePreview(sender, args);
            case "fish" -> handleFish(sender, args);
            default -> {
                sender.sendMessage(Component.text("输入 /farm 打开农场菜单。", NamedTextColor.YELLOW));
                yield true;
            }
        };
    }

    private boolean handleTrust(CommandSender sender, FarmService service, String[] args) {
        if (!(sender instanceof Player owner)) {
            sender.sendMessage(Component.text("该命令仅限玩家执行。", NamedTextColor.RED));
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("用法：/farm trust <玩家名>", NamedTextColor.YELLOW));
            return true;
        }
        FarmPlot plot = requireOwnPlot(owner, service);
        if (plot == null) {
            return true;
        }
        OfflinePlayer target = resolveOfflinePlayer(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("未找到玩家 \"" + args[1] + "\"（请确认玩家在线或曾登录过）。", NamedTextColor.RED));
            return true;
        }
        if (target.getUniqueId().equals(owner.getUniqueId())) {
            sender.sendMessage(Component.text("你已经是该农场的主人了。", NamedTextColor.YELLOW));
            return true;
        }
        String targetName = target.getName() != null ? target.getName() : args[1];
        try {
            boolean added = service.database().addMember(plot.plotIndex(), target.getUniqueId(), targetName);
            if (!added) {
                sender.sendMessage(Component.text(targetName + " 已在你的农场信任列表中。", NamedTextColor.YELLOW));
            } else {
                sender.sendMessage(Component.text("已将 " + targetName + " 加入你的农场协作列表。", NamedTextColor.GREEN));
                Player online = target.getPlayer();
                if (online != null && online.isOnline()) {
                    online.sendMessage(Component.text(owner.getName() + " 邀请你协作打理 TA 的农场（通过 /farm 菜单 → 参观其他农场进入）。", NamedTextColor.AQUA));
                }
            }
        } catch (SQLException e) {
            sender.sendMessage(Component.text("添加信任成员失败，请查看控制台。", NamedTextColor.RED));
        }
        return true;
    }

    private boolean handleUntrust(CommandSender sender, FarmService service, String[] args) {
        if (!(sender instanceof Player owner)) {
            sender.sendMessage(Component.text("该命令仅限玩家执行。", NamedTextColor.RED));
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("用法：/farm untrust <玩家名>", NamedTextColor.YELLOW));
            return true;
        }
        FarmPlot plot = requireOwnPlot(owner, service);
        if (plot == null) {
            return true;
        }
        UUID targetUuid = null;
        String targetName = args[1];
        for (Map.Entry<UUID, String> entry : service.membersOf(plot).entrySet()) {
            if (entry.getValue().equalsIgnoreCase(args[1])) {
                targetUuid = entry.getKey();
                targetName = entry.getValue();
                break;
            }
        }
        if (targetUuid == null) {
            OfflinePlayer offline = resolveOfflinePlayer(args[1]);
            if (offline != null) {
                targetUuid = offline.getUniqueId();
                if (offline.getName() != null) {
                    targetName = offline.getName();
                }
            }
        }
        if (targetUuid == null) {
            sender.sendMessage(Component.text("信任列表中未找到 \"" + args[1] + "\"。", NamedTextColor.YELLOW));
            return true;
        }
        try {
            boolean removed = service.database().removeMember(plot.plotIndex(), targetUuid);
            if (!removed) {
                sender.sendMessage(Component.text(targetName + " 不在你的农场信任列表中。", NamedTextColor.YELLOW));
            } else {
                sender.sendMessage(Component.text("已将 " + targetName + " 移出你的农场协作列表。", NamedTextColor.GREEN));
            }
        } catch (SQLException e) {
            sender.sendMessage(Component.text("移除信任成员失败，请查看控制台。", NamedTextColor.RED));
        }
        return true;
    }

    private boolean handleMembers(CommandSender sender, FarmService service) {
        if (!(sender instanceof Player owner)) {
            sender.sendMessage(Component.text("该命令仅限玩家执行。", NamedTextColor.RED));
            return true;
        }
        FarmPlot plot = requireOwnPlot(owner, service);
        if (plot == null) {
            return true;
        }
        Map<UUID, String> members = service.membersOf(plot);
        if (members.isEmpty()) {
            sender.sendMessage(Component.text("你的农场暂无协作好友，可使用 /farm trust <玩家> 添加。", NamedTextColor.GRAY));
            return true;
        }
        sender.sendMessage(Component.text("农场协作好友（" + members.size() + "）：" + String.join(", ", members.values()), NamedTextColor.AQUA));
        return true;
    }

    private boolean handlePrivacy(CommandSender sender, FarmService service, String[] args) {
        if (!(sender instanceof Player owner)) {
            sender.sendMessage(Component.text("该命令仅限玩家执行。", NamedTextColor.RED));
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("用法：/farm privacy <open|closed>", NamedTextColor.YELLOW));
            return true;
        }
        FarmPlot plot = requireOwnPlot(owner, service);
        if (plot == null) {
            return true;
        }
        String mode = args[1].toLowerCase(Locale.ROOT);
        Boolean allow = switch (mode) {
            case "open", "public", "on" -> true;
            case "closed", "private", "off" -> false;
            default -> null;
        };
        if (allow == null) {
            sender.sendMessage(Component.text("用法：/farm privacy <open|closed>", NamedTextColor.YELLOW));
            return true;
        }
        try {
            service.database().setAllowVisit(plot.plotIndex(), allow);
            sender.sendMessage(Component.text(
                    allow ? "你的农场已开放给其他玩家参观。" : "你的农场已关闭陌生人参观（协作好友仍可进入）。",
                    NamedTextColor.GREEN
            ));
        } catch (SQLException e) {
            sender.sendMessage(Component.text("更新参观权限失败，请查看控制台。", NamedTextColor.RED));
        }
        return true;
    }

    private boolean handleInfo(CommandSender sender, FarmService service) {
        FarmPlot plot = null;
        if (sender instanceof Player player) {
            if (service.isFarmWorld(player.getWorld())) {
                plot = service.plotAt(player.getLocation());
            }
            if (plot == null) {
                plot = service.plotByOwner(player.getUniqueId());
            }
        }
        if (plot == null) {
            sender.sendMessage(Component.text("暂无可显示的农场信息（请先通过 /farm 菜单创建你的农场）。", NamedTextColor.YELLOW));
            return true;
        }
        FarmGrid.PlotBounds bounds = service.boundsOf(plot);
        sender.sendMessage(Component.text("=== 农场信息 (#" + plot.plotIndex() + ") ===", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("主人：" + plot.ownerName()
                + "  |  参观：" + (plot.allowVisit() ? "开放" : "关闭")
                + "  |  协作人数：" + service.membersOf(plot).size(), NamedTextColor.WHITE));
        sender.sendMessage(Component.text("尺寸：" + service.grid().plotSize() + "x" + service.grid().plotSize()
                + "  |  中心：(" + bounds.centerX() + ", " + bounds.centerZ() + ")"
                + "  |  范围：X[" + bounds.minX() + ".." + bounds.maxX() + "] Z[" + bounds.minZ() + ".." + bounds.maxZ() + "]",
                NamedTextColor.AQUA));
        sender.sendMessage(Component.text("初始模板：" + (plot.templatePasted() ? "已粘贴" : "未粘贴"), NamedTextColor.GRAY));
        return true;
    }

    private boolean handleRepaste(CommandSender sender, FarmService service, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(Component.text("你没有权限执行此命令。", NamedTextColor.RED));
            return true;
        }
        FarmPlot plot;
        if (args.length >= 2) {
            plot = service.plotByOwnerName(args[1]);
        } else if (sender instanceof Player player) {
            plot = service.isFarmWorld(player.getWorld())
                    ? service.plotAt(player.getLocation())
                    : null;
            if (plot == null) {
                plot = service.plotByOwner(player.getUniqueId());
            }
        } else {
            sender.sendMessage(Component.text("控制台请指定玩家名：/farm repaste <玩家名>", NamedTextColor.YELLOW));
            return true;
        }
        if (plot == null) {
            sender.sendMessage(Component.text("找不到目标农场。", NamedTextColor.RED));
            return true;
        }
        service.repastePlot(sender, plot);
        return true;
    }

    private boolean handleGive(CommandSender sender, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(Component.text("你没有权限执行此命令。", NamedTextColor.RED));
            return true;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            sender.sendMessage(Component.text("作物系统尚未初始化。", NamedTextColor.RED));
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage(Component.text("用法：/farm give <玩家> <hoe|can|seed|produce> [作物ID] [数量]", NamedTextColor.YELLOW));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("玩家 \"" + args[1] + "\" 不在线。", NamedTextColor.RED));
            return true;
        }
        String kind = args[2].toLowerCase(Locale.ROOT);
        ItemStack given;
        switch (kind) {
            case "hoe" -> {
                FarmToolTier tier = args.length >= 4 ? FarmToolTier.parse(args[3]) : FarmToolTier.IRON;
                given = cropService.itemFactory().createHoe(tier);
            }
            case "can", "watering_can" -> {
                FarmToolTier tier = args.length >= 4 ? FarmToolTier.parse(args[3]) : FarmToolTier.IRON;
                given = cropService.itemFactory().createWateringCan(tier, tier.canCapacity());
            }
            case "seed", "produce" -> {
                if (args.length < 4) {
                    sender.sendMessage(Component.text("请指定作物 ID：" + String.join(", ", cropService.registry().ids()), NamedTextColor.YELLOW));
                    return true;
                }
                CropDefinition def = cropService.registry().get(args[3]);
                if (def == null) {
                    sender.sendMessage(Component.text("未知作物 ID：" + args[3], NamedTextColor.RED));
                    return true;
                }
                int amount = 1;
                if (args.length >= 5) {
                    try {
                        amount = Math.max(1, Math.min(64, Integer.parseInt(args[4])));
                    } catch (NumberFormatException e) {
                        sender.sendMessage(Component.text("数量必须是数字。", NamedTextColor.RED));
                        return true;
                    }
                }
                given = kind.equals("seed")
                        ? cropService.itemFactory().createSeed(def, amount)
                        : cropService.itemFactory().createProduce(def, amount, "NORMAL");
            }
            default -> {
                sender.sendMessage(Component.text("类型仅支持：hoe / can / seed / produce", NamedTextColor.YELLOW));
                return true;
            }
        }
        var leftover = target.getInventory().addItem(given);
        leftover.values().forEach(rest -> target.getWorld().dropItemNaturally(target.getLocation(), rest));
        sender.sendMessage(Component.text("已发放农场物品给 " + target.getName() + "。", NamedTextColor.GREEN));
        return true;
    }

    private boolean handleGrow(CommandSender sender, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(Component.text("你没有权限执行此命令。", NamedTextColor.RED));
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("该子命令仅限玩家在游戏内执行。", NamedTextColor.RED));
            return true;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            sender.sendMessage(Component.text("作物系统尚未初始化。", NamedTextColor.RED));
            return true;
        }
        int radius = 8;
        if (args.length >= 2) {
            try {
                radius = Math.max(1, Math.min(64, Integer.parseInt(args[1])));
            } catch (NumberFormatException e) {
                sender.sendMessage(Component.text("半径必须是数字。", NamedTextColor.RED));
                return true;
            }
        }
        int count = cropService.forceGrowNear(player.getLocation(), radius);
        sender.sendMessage(Component.text("已将周围 " + radius + " 格内 " + count + " 株作物推进 1 个生长阶段。", NamedTextColor.GREEN));
        return true;
    }

    private boolean handlePreview(CommandSender sender, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(Component.text("你没有权限执行此命令。", NamedTextColor.RED));
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("该子命令仅限玩家在游戏内执行。", NamedTextColor.RED));
            return true;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            sender.sendMessage(Component.text("作物系统尚未初始化。", NamedTextColor.RED));
            return true;
        }
        String mode = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : cropService.currentSeason().id().toLowerCase(Locale.ROOT);
        if (mode.equals("clear")) {
            boolean cleared = cropService.clearPreview(player);
            sender.sendMessage(Component.text(
                    cleared ? "已清除你的作物材质预览阵列。" : "你当前没有开启预览阵列。",
                    cleared ? NamedTextColor.GREEN : NamedTextColor.YELLOW
            ));
            return true;
        }
        Season filter;
        String label;
        switch (mode) {
            case "all" -> {
                filter = null;
                label = "全部四季";
            }
            case "spring" -> {
                filter = Season.SPRING;
                label = "春季";
            }
            case "summer" -> {
                filter = Season.SUMMER;
                label = "夏季";
            }
            case "autumn", "fall" -> {
                filter = Season.AUTUMN;
                label = "秋季";
            }
            case "winter" -> {
                filter = Season.WINTER;
                label = "冬季";
            }
            default -> {
                sender.sendMessage(Component.text("用法：/farm preview [spring|summer|autumn|winter|all|clear]", NamedTextColor.YELLOW));
                return true;
            }
        }
        int spawned = cropService.showPreview(player, filter);
        sender.sendMessage(Component.text(
                "已在你面前铺开【" + label + "】预览阵列（共 " + spawned + " 株，纯发包不落库；使用 /farm preview clear 清除）。",
                NamedTextColor.GREEN
        ));
        return true;
    }

    private FarmPlot requireOwnPlot(Player owner, FarmService service) {
        FarmPlot plot = service.plotByOwner(owner.getUniqueId());
        if (plot == null) {
            owner.sendMessage(Component.text("你还没有农场，请先通过 /farm 菜单创建。", NamedTextColor.YELLOW));
        }
        return plot;
    }

    private OfflinePlayer resolveOfflinePlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached != null && cached.getUniqueId() != null ? cached : null;
    }

    private boolean handleFish(CommandSender sender, String[] args) {
        SeasonalFishingService fishingService = SeasonalFishingService.instance();
        if (fishingService == null) {
            sender.sendMessage(Component.text("季节性钓鱼系统尚未初始化。", NamedTextColor.RED));
            return true;
        }
        if (args.length == 1 || args[1].equalsIgnoreCase("codex")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开鱼类图鉴。", NamedTextColor.RED));
                return true;
            }
            SeasonalFishCodexMenu.open(player);
            return true;
        }
        if (args[1].equalsIgnoreCase("tackle")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开钓具装配台。", NamedTextColor.RED));
                return true;
            }
            SeasonalFishingTackleMenu.open(player);
            return true;
        }
        if (args[1].equalsIgnoreCase("shop")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开钓具商店。", NamedTextColor.RED));
                return true;
            }
            SeasonalFishingShopMenu.open(player);
            return true;
        }
        if (args[1].equalsIgnoreCase("records")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("该命令仅限玩家在游戏内打开鱼王纪录榜。", NamedTextColor.RED));
                return true;
            }
            SeasonalFishRecordsMenu.open(player);
            return true;
        }
        if (args[1].equalsIgnoreCase("gear")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("该命令仅限玩家在游戏内获取测试钓具。", NamedTextColor.RED));
                return true;
            }
            if (args.length < 4) {
                sender.sendMessage(Component.text("用法：/farm fish gear <rod|bobber|hook|bait> <ID> [数量]", NamedTextColor.YELLOW));
                return true;
            }
            String part = args[2].toLowerCase(Locale.ROOT);
            String gearId = args[3];
            int amount = 1;
            if (args.length >= 5) {
                try {
                    amount = Math.max(1, Math.min(64, Integer.parseInt(args[4])));
                } catch (NumberFormatException ignored) {
                }
            }
            FishingGearConfig cfg = fishingService.gearConfig();
            ItemStack item = switch (part) {
                case "rod" -> cfg.rod(gearId) != null ? fishingService.gearItemFactory().createRod(cfg.rod(gearId), cfg) : null;
                case "bobber" -> cfg.bobber(gearId) != null ? fishingService.gearItemFactory().createBobber(cfg.bobber(gearId), 1) : null;
                case "hook" -> cfg.hook(gearId) != null ? fishingService.gearItemFactory().createHook(cfg.hook(gearId), 1) : null;
                case "bait" -> cfg.bait(gearId) != null ? fishingService.gearItemFactory().createBait(cfg.bait(gearId), amount) : null;
                default -> null;
            };
            if (item == null) {
                sender.sendMessage(Component.text("未知钓具类型或 ID：" + part + " / " + gearId, NamedTextColor.RED));
                return true;
            }
            player.getInventory().addItem(item);
            sender.sendMessage(Component.text("已发放钓具：" + gearId, NamedTextColor.GREEN));
            return true;
        }
        if (args[1].equalsIgnoreCase("give")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("该命令仅限玩家在游戏内测试获取鱼类。", NamedTextColor.RED));
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(Component.text("用法：/farm fish give <鱼ID> [数量]", NamedTextColor.YELLOW));
                return true;
            }
            SeasonalFishDefinition def = fishingService.registry().get(args[2]);
            if (def == null) {
                sender.sendMessage(Component.text("未知的季节鱼 ID：" + args[2], NamedTextColor.RED));
                return true;
            }
            int amount = 1;
            if (args.length >= 4) {
                try {
                    amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
                } catch (NumberFormatException ignored) {
                }
            }
            double midLen = (def.minCm() + def.maxCm()) / 2.0;
            ItemStack item = fishingService.itemFactory().createFish(def, "NORMAL", midLen, amount);
            player.getInventory().addItem(item);
            sender.sendMessage(Component.text("已发放 " + def.displayName() + " ×" + amount, NamedTextColor.GREEN));
            return true;
        }
        if (!sender.isOp()) {
            sender.sendMessage(Component.text("用法：/farm fish [codex | tackle | shop | records]", NamedTextColor.YELLOW));
            return true;
        }
        sender.sendMessage(Component.text("用法：/farm fish [codex | tackle | shop | give <鱼ID> [数量] | gear <rod|bobber|hook|bait> <ID> [数量]]", NamedTextColor.YELLOW));
        return true;
    }

    private static final List<String> SUBCOMMANDS =
            List.of("menu", "shop", "sell", "upgrade", "quest", "stats", "craft", "ranch", "fish", "trust", "untrust", "members", "privacy", "info", "repaste", "give", "grow", "preview");

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String alias, @NotNull String[] args) {
        if (!canOpen(sender) || !allowed(sender.isOp(), args)) {
            return List.of();
        }
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(s -> sender.isOp() || !ADMIN.contains(s))
                    .filter(s -> s.startsWith(prefix)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            if (sub.equals("privacy")) {
                return List.of("open", "closed").stream().filter(s -> s.startsWith(prefix)).toList();
            }
            if (sub.equals("grow")) {
                return List.of("4", "8", "16", "32").stream().filter(s -> s.startsWith(prefix)).toList();
            }
            if (sub.equals("preview")) {
                return List.of("spring", "summer", "autumn", "winter", "all", "clear").stream()
                        .filter(s -> s.startsWith(prefix)).toList();
            }
            if (sub.equals("fish")) {
                return List.of("codex", "tackle", "shop", "records", "give", "gear").stream()
                        .filter(s -> allowed(sender.isOp(), new String[]{"fish", s}))
                        .filter(s -> s.startsWith(prefix)).toList();
            }
            if (sub.equals("untrust") || sub.equals("remove") || sub.equals("kick")) {
                FarmService service = FarmService.instance();
                if (service != null && sender instanceof Player player) {
                    FarmPlot plot = service.plotByOwner(player.getUniqueId());
                    if (plot != null) {
                        return service.membersOf(plot).values().stream()
                                .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix))
                                .toList();
                    }
                }
            }
            if (sub.equals("trust") || sub.equals("invite") || sub.equals("add") || sub.equals("give")) {
                return Bukkit.getOnlinePlayers().stream()
                        .map(Player::getName)
                        .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .toList();
            }
            if (sub.equals("repaste")) {
                List<String> names = new ArrayList<>();
                FarmService service = FarmService.instance();
                if (service != null) {
                    for (FarmPlot plot : service.database().allPlots()) {
                        names.add(plot.ownerName());
                    }
                }
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (names.stream().noneMatch(n -> n.equalsIgnoreCase(online.getName()))) {
                        names.add(online.getName());
                    }
                }
                return names.stream()
                        .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .toList();
            }
        }
        if (sub.equals("fish") && args.length >= 3 && args[1].equalsIgnoreCase("gear")) {
            if (args.length == 3) {
                String prefix = args[2].toLowerCase(Locale.ROOT);
                return List.of("rod", "bobber", "hook", "bait").stream().filter(s -> s.startsWith(prefix)).toList();
            }
            if (args.length == 4) {
                SeasonalFishingService fishingService = SeasonalFishingService.instance();
                if (fishingService != null) {
                    FishingGearConfig cfg = fishingService.gearConfig();
                    String part = args[2].toLowerCase(Locale.ROOT);
                    String prefix = args[3].toLowerCase(Locale.ROOT);
                    List<String> ids = switch (part) {
                        case "rod" -> cfg.allRods().stream().map(FishingGearConfig.RodDef::id).toList();
                        case "bobber" -> cfg.allBobbers().stream().map(FishingGearConfig.BobberDef::id).toList();
                        case "hook" -> cfg.allHooks().stream().map(FishingGearConfig.HookDef::id).toList();
                        case "bait" -> cfg.allBaits().stream().map(FishingGearConfig.BaitDef::id).toList();
                        default -> List.of();
                    };
                    return ids.stream().filter(id -> id.startsWith(prefix)).toList();
                }
            }
            if (args.length == 5 && args[2].equalsIgnoreCase("bait")) {
                String prefix = args[4];
                return List.of("1", "16", "64").stream().filter(s -> s.startsWith(prefix)).toList();
            }
        }
        if (sub.equals("fish") && args.length >= 3 && args[1].equalsIgnoreCase("give")) {
            if (args.length == 3) {
                SeasonalFishingService fishingService = SeasonalFishingService.instance();
                if (fishingService != null) {
                    String prefix = args[2].toLowerCase(Locale.ROOT);
                    return fishingService.registry().all().stream()
                            .map(SeasonalFishDefinition::id)
                            .filter(id -> id.startsWith(prefix))
                            .toList();
                }
            }
            if (args.length == 4) {
                String prefix = args[3];
                return List.of("1", "4", "16").stream().filter(s -> s.startsWith(prefix)).toList();
            }
        }
        if (sub.equals("give")) {
            if (args.length == 3) {
                String prefix = args[2].toLowerCase(Locale.ROOT);
                return List.of("hoe", "can", "seed", "produce").stream()
                        .filter(s -> s.startsWith(prefix))
                        .toList();
            }
            if (args.length == 4 && (args[2].equalsIgnoreCase("hoe") || args[2].equalsIgnoreCase("can"))) {
                String prefix = args[3].toLowerCase(Locale.ROOT);
                return List.of("iron", "copper", "gold", "iridium").stream().filter(s -> s.startsWith(prefix)).toList();
            }
            if (args.length == 4 && (args[2].equalsIgnoreCase("seed") || args[2].equalsIgnoreCase("produce"))) {
                CropService cropService = CropService.instance();
                if (cropService != null) {
                    String prefix = args[3].toLowerCase(Locale.ROOT);
                    return cropService.registry().ids().stream()
                            .filter(s -> s.startsWith(prefix))
                            .toList();
                }
            }
            if (args.length == 5 && (args[2].equalsIgnoreCase("seed") || args[2].equalsIgnoreCase("produce"))) {
                String prefix = args[4];
                return List.of("1", "8", "16", "64").stream().filter(s -> s.startsWith(prefix)).toList();
            }
        }
        return List.of();
    }
}
