package com.mlc.mlc.totalassault.reward;

import com.google.gson.Gson;
import com.mlc.mlc.mlcmain.mail.MailService;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.data.Datamanager;
import com.mlc.mlc.totalassault.data.Filereader;
import com.mlc.mlc.totalassault.data.TotalAssaultStorage;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Level;

/** 总力战奖励入队、幂等投递与活动结束排行结算服务。 */
public final class RewardService {
    private static final Gson GSON = new Gson();
    private static final long ACTIVITY_DURATION_SECONDS = 7L * 24 * 60 * 60;

    public record SettlementResult(boolean executed, String message, int players, int enqueued, int delivered) {}

    private record DeliveryPayload(String title, double money, long taCoins, List<String> items,
                                   List<String> commands, int rank, String tierName) {}

    private final JavaPlugin plugin;
    private final Supplier<Filereader.ActivityConfig> activitySupplier;
    private volatile RewardConfig config;
    private volatile String settledActivityId;

    public RewardService(JavaPlugin plugin, Supplier<Filereader.ActivityConfig> activitySupplier) {
        this.plugin = plugin;
        this.activitySupplier = activitySupplier;
        this.config = RewardConfig.load(plugin);
    }

    public RewardConfig config() {
        return config;
    }

    public void reload() {
        this.config = RewardConfig.load(plugin);
        this.settledActivityId = null;
    }

    public static String clearKey(String challengeId) {
        return "clear:" + challengeId;
    }

    public static String firstClearKey(String activityId, UUID playerId, String difficulty) {
        return "first_clear:" + activityId + ":" + playerId + ":" + difficulty.toLowerCase(Locale.ROOT);
    }

    public static String rankKey(String activityId, UUID playerId) {
        return "rank:" + activityId + ":" + playerId;
    }

    public static String sweepKey() {
        return "sweep:" + UUID.randomUUID();
    }

    /** 检查玩家当期是否已领取指定难度的首通奖励。 */
    public boolean hasClaimedFirstClear(UUID playerId, String difficulty) {
        try {
            return Datamanager.hasRewardKey(firstClearKey(activitySupplier.get().id(), playerId, difficulty));
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.WARNING, "查询首通奖励状态失败", exception);
            return false;
        }
    }

    /** 击败 Boss 后入队并发放单次通关奖励，以及（如为本期该难度首次通关）首通奖励。 */
    public void grantClearRewards(Player player, String challengeId, String difficulty) {
        Instant now = Instant.now();
        Filereader.ActivityConfig activity = activitySupplier.get();
        RewardConfig current = this.config;
        String diffUpper = difficulty.toUpperCase(Locale.ROOT);

        RewardBundle clear = current.clearReward(difficulty);
        if (!clear.isEmpty()) {
            DeliveryPayload payload = new DeliveryPayload(
                    "总力战通关奖励（" + diffUpper + "）",
                    clear.money(), clear.taCoins(), clear.items(), clear.commands(), 0, "");
            enqueueAndDeliver(new TotalAssaultStorage.Reward(
                    clearKey(challengeId), activity.id(), player.getUniqueId(), challengeId, "CLEAR", encode(payload)),
                    payload, now);
        }

        // 每个难度每期仅首次通关发放一次，不补发低难度首通。
        RewardBundle firstClear = current.firstClearReward(difficulty);
        if (!firstClear.isEmpty()) {
            DeliveryPayload payload = new DeliveryPayload(
                    "总力战首通奖励（" + diffUpper + "）",
                    firstClear.money(), firstClear.taCoins(), firstClear.items(), firstClear.commands(), 0, "");
            enqueueAndDeliver(new TotalAssaultStorage.Reward(
                    firstClearKey(activity.id(), player.getUniqueId(), difficulty),
                    activity.id(), player.getUniqueId(), challengeId, "CLEAR", encode(payload)),
                    payload, now);
        }
    }

    /** 消耗 1 张挑战票扫荡本期已通关的难度，发放单次通关奖励，不计入排行榜也不重复发首通。 */
    public boolean sweep(Player player, String difficulty) {
        Instant now = Instant.now();
        Filereader.ActivityConfig activity = activitySupplier.get();
        String diffUpper = difficulty.toUpperCase(Locale.ROOT);
        RewardBundle clear = this.config.clearReward(difficulty);
        DeliveryPayload payload = clear.isEmpty() ? null : new DeliveryPayload(
                "总力战扫荡奖励（" + diffUpper + "）",
                clear.money(), clear.taCoins(), clear.items(), clear.commands(), 0, "");
        TotalAssaultStorage.Reward record = payload == null ? null : new TotalAssaultStorage.Reward(
                sweepKey(), activity.id(), player.getUniqueId(), null, "CLEAR", encode(payload));

        TotalAssaultStorage.SweepResult result;
        try {
            result = Datamanager.sweepDifficulty(player.getUniqueId(), activity.id(), difficulty, record, now);
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "总力战扫荡失败", exception);
            player.sendMessage(TaText.line("<#ffb4a8>扫荡失败，请稍后再试。"));
            return false;
        }

        switch (result.status()) {
            case ACTIVITY_INACTIVE -> {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(TaText.line("<#ffb4a8>当前活动未开放，无法扫荡。"));
                return false;
            }
            case HAS_ACTIVE_CHALLENGE -> {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(TaText.line("<#ffb4a8>你当前已有进行中的挑战，请先结束当前挑战后再扫荡。"));
                return false;
            }
            case NOT_CLEARED -> {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(TaText.line("<#ffb4a8>今日尚未通关 " + TaText.escape(diffUpper) + "，每日需手打通关一次该难度后才可扫荡。"));
                return false;
            }
            case NO_TICKETS -> {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(TaText.line("<#ffb4a8>今日剩余挑战票不足，无法扫荡。"));
                return false;
            }
            case SUCCESS -> {
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
                if (record != null && payload != null) {
                    deliverOne(record, payload, now);
                }
                player.sendMessage(TaText.line("<#b8ffde>已完成 <#ffd166>" + TaText.escape(diffUpper)
                        + " <#b8ffde>扫荡，今日剩余挑战票：<#ffd166>" + result.remainingTickets() + " <#b8ffde>张。"));
                return true;
            }
        }
        return false;
    }

    /** 定时检查活动是否已结束；结束后自动完成一次排行结算，并补发未完成的奖励。 */
    public void tick(Instant now) throws SQLException {
        Filereader.ActivityConfig activity = activitySupplier.get();
        if (activity == null || activity.id().equals(settledActivityId)) return;
        Instant end = activity.start().plusSeconds(ACTIVITY_DURATION_SECONDS);
        if (!now.isBefore(end)) {
            if (Datamanager.isActivitySettled(activity.id())) {
                settledActivityId = activity.id();
                return;
            }
            SettlementResult result = settleRanking(false, now);
            if (result.executed()) {
                settledActivityId = activity.id();
                plugin.getLogger().info("[总力战] 自动排行结算完成：" + result.message());
            }
        }
    }

    /**
     * 结算本期排行榜奖励。
     *
     * @param force true 时允许在活动结束前手动测试结算（仍受已结算标记保护，不重复发奖）
     */
    public SettlementResult settleRanking(boolean force, Instant now) throws SQLException {
        Filereader.ActivityConfig activity = activitySupplier.get();
        Instant end = activity.start().plusSeconds(ACTIVITY_DURATION_SECONDS);
        if (!force && now.isBefore(end)) {
            return new SettlementResult(false, "当前活动尚未结束，无法结算排行奖励（如需强制结算请使用 /ta settle force）。", 0, 0, 0);
        }
        if (Datamanager.isActivitySettled(activity.id())) {
            settledActivityId = activity.id();
            int retried = deliverPending(now);
            return new SettlementResult(false, "本期活动已完成过排行结算"
                    + (retried > 0 ? "，已补发 " + retried + " 笔待投递奖励。" : "。"), 0, 0, retried);
        }

        List<TotalAssaultStorage.RankingEntry> entries = Datamanager.ranking(activity.id());
        RewardConfig current = this.config;
        int total = entries.size();
        int enqueued = 0;

        for (int i = 0; i < total; i++) {
            int rank = i + 1;
            TotalAssaultStorage.RankingEntry entry = entries.get(i);
            Optional<RewardConfig.RankTier> matched = current.matchRankTier(rank, total);
            if (matched.isEmpty()) continue;
            RewardConfig.RankTier tier = matched.get();
            if (tier.reward().isEmpty()) continue;

            DeliveryPayload payload = new DeliveryPayload(
                    "总力战排行结算（第 " + rank + " 名 · " + stripMiniTags(tier.displayName()) + "）",
                    tier.reward().money(), tier.reward().taCoins(),
                    tier.reward().items(), tier.reward().commands(),
                    rank, stripMiniTags(tier.displayName()));
            TotalAssaultStorage.Reward record = new TotalAssaultStorage.Reward(
                    rankKey(activity.id(), entry.player()),
                    activity.id(), entry.player(), null, "RANK", encode(payload));
            if (Datamanager.enqueueReward(record, now)) {
                enqueued++;
            }
        }

        Datamanager.markActivitySettled(activity.id(), total, now);
        settledActivityId = activity.id();
        int delivered = deliverPending(now);
        String summary = "参与 " + total + " 人，入队 " + enqueued + " 笔排行奖励，已投递 " + delivered + " 笔。";
        return new SettlementResult(true, summary, total, enqueued, delivered);
    }

    /** 补发所有处于 PENDING 状态的奖励（插件启动或结算后调用）。 */
    public int deliverPending(Instant now) throws SQLException {
        List<TotalAssaultStorage.Reward> pending = Datamanager.pendingRewards();
        int delivered = 0;
        for (TotalAssaultStorage.Reward reward : pending) {
            try {
                DeliveryPayload payload = decode(reward.payload());
                if (deliverOne(reward, payload, now)) {
                    delivered++;
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "解析待投递总力战奖励失败：" + reward.key(), exception);
            }
        }
        return delivered;
    }

    private void enqueueAndDeliver(TotalAssaultStorage.Reward record, DeliveryPayload payload, Instant now) {
        try {
            if (!Datamanager.enqueueReward(record, now)) {
                return;
            }
            deliverOne(record, payload, now);
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "总力战奖励入队失败：" + record.key(), exception);
        }
    }

    private boolean deliverOne(TotalAssaultStorage.Reward record, DeliveryPayload payload, Instant now) {
        UUID playerId = record.player();
        boolean anyDelivered = false;

        // 1. 发放 Vault 经济（单步失败记日志并跳过，避免阻塞或重复发奖）
        if (payload.money() > 0.0) {
            try {
                Economy economy = vaultEconomy();
                if (economy != null) {
                    OfflinePlayer offline = Bukkit.getOfflinePlayer(playerId);
                    var response = economy.depositPlayer(offline, payload.money());
                    if (response.transactionSuccess()) {
                        anyDelivered = true;
                    } else {
                        plugin.getLogger().warning("发放 Vault 经济失败，已跳过：" + record.key() + " -> " + response.errorMessage);
                    }
                } else {
                    plugin.getLogger().warning("未找到 Vault 经济服务，跳过经济奖励：" + record.key());
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "发放 Vault 经济异常，已跳过：" + record.key(), exception);
            }
        }

        // 2. 发放总力战虚拟硬币
        if (payload.taCoins() > 0L) {
            try {
                Datamanager.addCoins(playerId, payload.taCoins(), now);
                anyDelivered = true;
            } catch (SQLException | RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "发放总力战硬币异常，已跳过：" + record.key(), exception);
            }
        }

        // 3. 解析物品并写入邮箱
        List<ItemStack> resolvedItems = new ArrayList<>();
        List<String> itemSummaries = new ArrayList<>();
        if (payload.items() != null) {
            for (String spec : payload.items()) {
                Optional<ItemStack> resolved = RewardItemResolver.resolve(spec);
                if (resolved.isPresent()) {
                    resolvedItems.add(resolved.get());
                    itemSummaries.add(RewardItemResolver.describeWithSprite(spec));
                } else {
                    plugin.getLogger().warning("总力战奖励物品配置无效，已跳过：" + spec + "（" + record.key() + "）");
                }
            }
        }
        if (!resolvedItems.isEmpty()) {
            try {
                MailService.sendItems(playerId, resolvedItems, null);
                anyDelivered = true;
            } catch (IOException | RuntimeException exception) {
                itemSummaries.clear();
                plugin.getLogger().log(Level.SEVERE, "发送总力战邮件物品失败，已跳过：" + record.key(), exception);
            }
        }

        // 4. 执行可选控制台命令
        if (payload.commands() != null && !payload.commands().isEmpty()) {
            try {
                OfflinePlayer offline = Bukkit.getOfflinePlayer(playerId);
                String playerName = offline.getName() != null ? offline.getName() : playerId.toString();
                for (String rawCmd : payload.commands()) {
                    if (rawCmd == null || rawCmd.isBlank()) continue;
                    String command = rawCmd
                            .replace("%player%", playerName)
                            .replace("%uuid%", playerId.toString())
                            .replace("%rank%", String.valueOf(payload.rank()))
                            .replace("%tier%", payload.tierName() == null ? "" : payload.tierName());
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                }
                anyDelivered = true;
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "执行总力战奖励命令异常，已跳过：" + record.key(), exception);
            }
        }

        // 5. 统一标记已投递，未发出的部分自动跳过不重试
        try {
            Datamanager.markRewardDelivered(record.key(), now);
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "标记总力战奖励已投递失败：" + record.key(), exception);
            return false;
        }

        // 6. 在线玩家实时反馈
        if (anyDelivered) {
            Player online = Bukkit.getPlayer(playerId);
            if (online != null && online.isOnline()) {
                online.sendMessage(buildNotice(payload, itemSummaries));
            }
        }
        return true;
    }

    private Component buildNotice(DeliveryPayload payload, List<String> itemSummaries) {
        List<String> parts = new ArrayList<>();
        if (payload.money() > 0.0) {
            parts.add("<#ffd166>" + formatMoney(payload.money()) + " " + RewardItemResolver.MONEY_SPRITE);
        }
        if (payload.taCoins() > 0L) {
            parts.add("<#7ce8ff>" + payload.taCoins() + " " + RewardItemResolver.TA_COIN_SPRITE);
        }
        if (!itemSummaries.isEmpty()) {
            parts.add(String.join("<#aab8b0>、", itemSummaries) + " <#aab8b0>（已发至邮箱）");
        }
        String detail = parts.isEmpty() ? "<#aab8b0>无" : String.join(" <#aab8b0>+ ", parts);
        return TaText.line("<#ffd166>[总力战] <#b8ffde>" + TaText.escape(payload.title()) + "：<#ffffff>" + detail);
    }

    private Economy vaultEconomy() {
        RegisteredServiceProvider<Economy> provider = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        return provider == null ? null : provider.getProvider();
    }

    private static byte[] encode(DeliveryPayload payload) {
        return GSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
    }

    private static DeliveryPayload decode(byte[] bytes) {
        return GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), DeliveryPayload.class);
    }

    private static String stripMiniTags(String text) {
        return text == null ? "" : text.replaceAll("<[^>]+>", "");
    }

    private static String formatMoney(double money) {
        if (money == Math.rint(money)) return String.valueOf((long) money);
        return String.format(Locale.ROOT, "%.2f", money);
    }
}
