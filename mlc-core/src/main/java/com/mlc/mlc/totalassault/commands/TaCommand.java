package com.mlc.mlc.totalassault.commands;

import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.Totalassault;
import com.mlc.mlc.totalassault.data.Datamanager;
import com.mlc.mlc.totalassault.data.Filereader;
import com.mlc.mlc.totalassault.data.TotalAssaultStorage;
import com.mlc.mlc.totalassault.data.difficulties;
import com.mlc.mlc.totalassault.menu.tamenu;
import com.mlc.mlc.totalassault.reward.RewardService;
import com.mlc.mlc.totalassault.world.Worldmanager;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** /ta 主命令：玩家无参打开总力战菜单；OP 支持子命令与 Tab 补全。 */
public final class TaCommand implements BasicCommand {
    private static final long ACTIVITY_DURATION_SECONDS = 7L * 24 * 60 * 60;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));
    private static final List<String> SUBCOMMANDS = List.of("give", "settle", "reload", "clear");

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
            case "clear" -> clearRecords(sender, args);
            default -> sender.sendMessage(TaText.line(
                    "<#ffd166>用法：/ta give <玩家名或UUID> <数量> | /ta clear <玩家名或UUID> [序号|best|all] | /ta settle [force] | /ta reload"));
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
            if (sub.equals("clear")) {
                return filterPrefix(clearPlayerCandidates().stream(), args[1]);
            }
            if (sub.equals("settle")) {
                return filterPrefix(Stream.of("force"), args[1]);
            }
            return List.of();
        }
        if (args.length == 3 && sub.equals("give")) {
            return filterPrefix(Stream.of("1", "3"), args[2]);
        }
        if (args.length == 3 && sub.equals("clear")) {
            return filterPrefix(clearTargetCandidates(args[1]).stream(), args[2]);
        }
        return List.of();
    }

    private void clearRecords(CommandSender sender, String[] args) {
        if (args.length < 2 || args.length > 3) {
            sender.sendMessage(TaText.line("<#ffd166>用法：/ta clear <玩家名或UUID> [序号|记录ID|best|all]"));
            return;
        }
        UUID playerId = resolvePlayerId(args[1]);
        if (playerId == null) {
            sender.sendMessage(TaText.line("<#ffb4a8>找不到该玩家，请使用已登录过的玩家名或 UUID。"));
            return;
        }
        Filereader.ActivityConfig activity = Totalassault.currentActivity();
        if (activity == null) {
            sender.sendMessage(TaText.line("<#ffb4a8>当前没有加载总力战活动。"));
            return;
        }
        String displayName = playerDisplayName(playerId, args[1]);
        try {
            List<TotalAssaultStorage.ClearedChallengeSummary> records =
                    Datamanager.playerClearedChallenges(playerId, activity.id());
            if (args.length == 2) {
                sendClearedRecordList(sender, displayName, activity.name(), records);
                return;
            }
            if (records.isEmpty()) {
                sender.sendMessage(TaText.line("<#ffd166>" + TaText.escape(displayName) + " 在本期活动中没有已通关记录。"));
                return;
            }

            String selector = args[2];
            TotalAssaultStorage.ClearRecordResult result;
            String removedLabel;
            if (selector.equalsIgnoreCase("all")) {
                result = Datamanager.deleteAllClearedChallenges(playerId, activity.id());
                removedLabel = "全部 " + result.removedCount() + " 条通关记录";
            } else {
                TotalAssaultStorage.ClearedChallengeSummary target = selectRecord(records, selector);
                if (target == null) {
                    sender.sendMessage(TaText.line("<#ffb4a8>未找到匹配记录，请先执行 <#ffd166>/ta clear "
                            + TaText.escape(args[1]) + "<#ffb4a8> 查看可用编号。"));
                    return;
                }
                result = Datamanager.deleteClearedChallenge(playerId, activity.id(), target.challengeId());
                removedLabel = target.difficulty().toUpperCase(Locale.ROOT) + "（用时 " + formatDuration(target.battleMillis()) + "）";
            }

            for (String worldName : result.worldsToClean()) {
                try {
                    Worldmanager.deleteWorld(worldName);
                } catch (IOException | RuntimeException exception) {
                    plugin.getLogger().log(Level.WARNING, "清除记录后删除残留挑战世界失败：" + worldName, exception);
                }
            }
            if (result.removedCount() == 0) {
                sender.sendMessage(TaText.line("<#ffb4a8>未能清除记录，该记录可能已被移除。"));
                return;
            }

            String nextState;
            if (result.newBestScore().isPresent()) {
                TotalAssaultStorage.Score best = result.newBestScore().get();
                String diff = best.difficultyOrder() >= 0 && best.difficultyOrder() < activity.difficulties().size()
                        ? activity.difficulties().get(best.difficultyOrder()).toUpperCase(Locale.ROOT)
                        : "#" + best.difficultyOrder();
                nextState = "当前最佳成绩：" + diff + "（" + formatDuration(best.battleMillis()) + "）";
            } else {
                nextState = "已无通关记录（已从排行榜移除，解锁进度重置为起始难度）";
            }
            sender.sendMessage(TaText.line("<#b8ffde>已清除 <#ffd166>" + TaText.escape(displayName)
                    + "<#b8ffde> 的 " + TaText.escape(removedLabel) + "；" + TaText.escape(nextState) + "。"));
            plugin.getLogger().info("[总力战] 管理员 " + sender.getName() + " 清除了玩家 "
                    + displayName + "(" + playerId + ") 的 " + removedLabel + "；" + nextState);
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "清除总力战玩家记录失败", exception);
            sender.sendMessage(TaText.line("<#ffb4a8>清除失败，请检查服务器日志。"));
        }
    }

    private void sendClearedRecordList(CommandSender sender, String displayName, String activityName,
                                       List<TotalAssaultStorage.ClearedChallengeSummary> records) {
        if (records.isEmpty()) {
            sender.sendMessage(TaText.line("<#ffd166>" + TaText.escape(displayName) + " 在「"
                    + TaText.escape(activityName) + "」中没有已通关记录。"));
            return;
        }
        sender.sendMessage(TaText.line("<#ffd166>" + TaText.escape(displayName) + " <#b8ffde>在「"
                + TaText.escape(activityName) + "」中的通关记录（共 " + records.size() + " 条）："));
        for (int i = 0; i < records.size(); i++) {
            TotalAssaultStorage.ClearedChallengeSummary entry = records.get(i);
            long score = difficulties.fromId(entry.difficulty())
                    .map(d -> d.score(entry.battleMillis())).orElse(0L);
            String bestTag = entry.isBest() ? " <#ffd166>[当前最佳]" : "";
            String shortId = entry.challengeId().length() <= 8
                    ? entry.challengeId()
                    : entry.challengeId().substring(0, 8);
            sender.sendMessage(TaText.line("<#aab8b0>  #" + (i + 1) + " <#ffffff>"
                    + TaText.escape(entry.difficulty().toUpperCase(Locale.ROOT))
                    + " <#aab8b0>| 用时 <#ffffff>" + formatDuration(entry.battleMillis())
                    + " <#aab8b0>| 得分 <#ffffff>" + score
                    + " <#aab8b0>| " + DATE.format(Instant.ofEpochMilli(entry.endedAt()))
                    + bestTag + " <#71877a>(" + shortId + ")"));
        }
        sender.sendMessage(TaText.line("<#71877a>使用 <#ffd166>/ta clear " + TaText.escape(displayName)
                + " <序号|best|all> <#71877a>清除对应记录。"));
    }

    private static TotalAssaultStorage.ClearedChallengeSummary selectRecord(
            List<TotalAssaultStorage.ClearedChallengeSummary> records, String selector) {
        if (selector.equalsIgnoreCase("best")) {
            return records.stream().filter(TotalAssaultStorage.ClearedChallengeSummary::isBest)
                    .findFirst().orElse(null);
        }
        try {
            int index = Integer.parseInt(selector);
            if (index >= 1 && index <= records.size()) {
                return records.get(index - 1);
            }
            return null;
        } catch (NumberFormatException ignored) { }
        for (TotalAssaultStorage.ClearedChallengeSummary record : records) {
            if (record.challengeId().equalsIgnoreCase(selector)) return record;
        }
        return null;
    }

    private Set<String> clearPlayerCandidates() {
        Set<String> names = new LinkedHashSet<>();
        for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
        Filereader.ActivityConfig activity = Totalassault.currentActivity();
        if (activity != null) {
            try {
                for (TotalAssaultStorage.RankingEntry entry : Datamanager.ranking(activity.id())) {
                    String name = Bukkit.getOfflinePlayer(entry.player()).getName();
                    if (name != null && !name.isBlank()) names.add(name);
                }
            } catch (SQLException ignored) { }
        }
        return names;
    }

    private List<String> clearTargetCandidates(String playerArg) {
        List<String> base = new java.util.ArrayList<>(List.of("best", "all"));
        UUID playerId = resolvePlayerId(playerArg);
        Filereader.ActivityConfig activity = Totalassault.currentActivity();
        if (playerId != null && activity != null) {
            try {
                int count = Datamanager.playerClearedChallenges(playerId, activity.id()).size();
                IntStream.rangeClosed(1, count).mapToObj(String::valueOf).forEach(base::add);
            } catch (SQLException ignored) { }
        }
        return base;
    }

    private static UUID resolvePlayerId(String token) {
        if (token == null || token.isBlank()) return null;
        try {
            return UUID.fromString(token);
        } catch (IllegalArgumentException ignored) { }
        Player online = Bukkit.getPlayerExact(token);
        if (online != null) return online.getUniqueId();
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(token);
        return cached == null ? null : cached.getUniqueId();
    }

    private static String playerDisplayName(UUID playerId, String fallback) {
        String name = Bukkit.getOfflinePlayer(playerId).getName();
        return name != null && !name.isBlank() ? name : fallback;
    }

    private static String formatDuration(long millis) {
        long value = Math.max(0L, millis);
        long seconds = value / 1000L;
        return String.format(Locale.ROOT, "%d:%02d.%03d", seconds / 60L, seconds % 60L, value % 1000L);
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
