package com.mlc.mlc.totalassault.commands;

import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.Totalassault;
import com.mlc.mlc.totalassault.data.Datamanager;
import com.mlc.mlc.totalassault.data.Filereader;
import com.mlc.mlc.totalassault.menu.tamenu;
import com.mlc.mlc.totalassault.reward.RewardService;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Stream;

/** /ta 主命令：玩家无参打开总力战菜单；OP 支持子命令与 Tab 补全。 */
public final class TaCommand implements BasicCommand {
    private static final long ACTIVITY_DURATION_SECONDS = 7L * 24 * 60 * 60;
    private static final List<String> SUBCOMMANDS = List.of("give", "settle", "reload");

    private final JavaPlugin plugin;
    private final RewardService rewardService;

    public TaCommand(JavaPlugin plugin, RewardService rewardService) {
        this.plugin = plugin;
        this.rewardService = rewardService;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(TaText.line("<#b8ffde>只有玩家可以打开总力战菜单。"));
                return;
            }
            tamenu.open(player);
            return;
        }
        if (!sender.isOp()) {
            sender.sendMessage(TaText.line("<#ffb4a8>只有管理员可以使用总力战管理命令。"));
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "give" -> giveTickets(sender, args);
            case "settle" -> settleRanking(sender, args);
            case "reload" -> Totalassault.reloadAll(plugin, sender);
            default -> sender.sendMessage(TaText.line(
                    "<#ffd166>用法：/ta give <玩家名或UUID> <数量> | /ta settle [force] | /ta reload"));
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!sender.isOp()) return List.of();
        if (args.length == 0) return SUBCOMMANDS;
        if (args.length == 1) {
            return filterPrefix(SUBCOMMANDS.stream(), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (sub.equals("give")) {
                return filterPrefix(Bukkit.getOnlinePlayers().stream().map(Player::getName), args[1]);
            }
            if (sub.equals("settle")) {
                return filterPrefix(Stream.of("force"), args[1]);
            }
            return List.of();
        }
        if (args.length == 3 && sub.equals("give")) {
            return filterPrefix(Stream.of("1", "3"), args[2]);
        }
        return List.of();
    }

    private void settleRanking(CommandSender sender, String[] args) {
        if (args.length > 2 || (args.length == 2 && !args[1].equalsIgnoreCase("force"))) {
            sender.sendMessage(TaText.line("<#ffd166>用法：/ta settle [force]"));
            return;
        }
        boolean force = args.length == 2;
        try {
            RewardService.SettlementResult result = rewardService.settleRanking(force, Instant.now());
            sender.sendMessage(TaText.line((result.executed() ? "<#b8ffde>" : "<#ffd166>") + result.message()));
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "执行总力战排行结算失败", exception);
            sender.sendMessage(TaText.line("<#ffb4a8>排行结算失败，请检查服务器日志。"));
        }
    }

    private void giveTickets(CommandSender sender, String[] args) {
        if (args.length != 3) {
            sender.sendMessage(TaText.line("<#ffd166>用法：/ta give <玩家名或UUID> <数量>"));
            return;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[2]);
            if (amount <= 0) throw new NumberFormatException();
        } catch (NumberFormatException exception) {
            sender.sendMessage(TaText.line("<#ffb4a8>赠票数量必须是大于零的整数。"));
            return;
        }

        UUID playerId;
        try {
            playerId = UUID.fromString(args[1]);
        } catch (IllegalArgumentException exception) {
            OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[1]);
            if (target == null) {
                sender.sendMessage(TaText.line("<#ffb4a8>找不到该玩家，请使用已登录过的玩家名或 UUID。"));
                return;
            }
            playerId = target.getUniqueId();
        }
        Filereader.ActivityConfig activity = Totalassault.currentActivity();
        Instant now = Instant.now();
        if (now.isBefore(activity.start()) || !now.isBefore(activity.start().plusSeconds(ACTIVITY_DURATION_SECONDS))) {
            sender.sendMessage(TaText.line("<#ffb4a8>当前活动未开放，无法发放挑战票。"));
            return;
        }
        try {
            int total = Datamanager.giveTickets(playerId, activity.id(), amount, now);
            sender.sendMessage(TaText.line("<#b8ffde>已向 " + TaText.escape(args[1]) + " 发放 " + amount
                    + " 张挑战票，今日剩余 " + total + " 张。"));
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "发放总力战挑战票失败", exception);
            sender.sendMessage(TaText.line("<#ffb4a8>发放失败，请检查活动状态、票数上限及服务器日志。"));
        }
    }

    private static List<String> filterPrefix(Stream<String> candidates, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return candidates
                .filter(candidate -> candidate.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }
}
