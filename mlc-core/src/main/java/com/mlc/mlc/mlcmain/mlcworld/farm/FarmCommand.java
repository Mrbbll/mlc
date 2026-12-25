package com.mlc.mlc.mlcmain.mlcworld.farm;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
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

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("mlc.op")) {
            sender.sendMessage(Component.text("个人农场菜单目前仅对管理员开放。", NamedTextColor.RED));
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
            case "trust", "invite", "add" -> handleTrust(sender, service, args);
            case "untrust", "remove", "kick" -> handleUntrust(sender, service, args);
            case "members", "list" -> handleMembers(sender, service);
            case "privacy" -> handlePrivacy(sender, service, args);
            case "info" -> handleInfo(sender, service);
            case "repaste" -> handleRepaste(sender, service, args);
            default -> false;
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
        if (!sender.hasPermission("mlc.op")) {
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

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            if (!sender.hasPermission("mlc.op")) {
                return List.of();
            }
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> subs = new ArrayList<>(List.of("trust", "untrust", "members", "privacy", "info", "repaste"));
            return subs.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2) {
            if (!sender.hasPermission("mlc.op")) {
                return List.of();
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            String prefix = args[1].toLowerCase(Locale.ROOT);
            if (sub.equals("privacy")) {
                return List.of("open", "closed").stream().filter(s -> s.startsWith(prefix)).toList();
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
            if (sub.equals("trust") || sub.equals("invite") || sub.equals("add") || sub.equals("repaste")) {
                return Bukkit.getOnlinePlayers().stream()
                        .map(Player::getName)
                        .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .toList();
            }
        }
        return List.of();
    }
}
