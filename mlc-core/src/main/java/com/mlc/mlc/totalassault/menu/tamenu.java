package com.mlc.mlc.totalassault.menu;

import com.mlc.mlc.totalassault.ChallengeCreator;
import com.mlc.mlc.totalassault.battle.BattleManager;
import com.mlc.mlc.totalassault.boss.AssaultBoss;
import com.mlc.mlc.totalassault.boss.BossRegistry;
import com.mlc.mlc.totalassault.data.Datamanager;
import com.mlc.mlc.totalassault.data.Filereader;
import com.mlc.mlc.totalassault.data.TotalAssaultStorage;
import com.mlc.mlc.totalassault.reward.RewardBundle;
import com.mlc.mlc.totalassault.reward.RewardConfig;
import com.mlc.mlc.totalassault.reward.RewardItemResolver;
import com.mlc.mlc.totalassault.reward.RewardService;
import com.mlc.mlc.totalassault.shop.TaShopMenu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Level;

/** 总力战菜单；玩家、页码和查看对象均保存在各自的容器中。 */
public final class tamenu {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"));
    private static final int[] CONTENT = {10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40,41,42,43};
    private static final int BACK = 45, PREVIOUS = 46, RANK_REWARDS = 49, INFO = 4, NEXT = 52, CLOSE = 53;
    private static final int SMALL_BACK = 18, SMALL_STATUS = 20, SMALL_MODE = 21, SMALL_RECORD = 22, SMALL_RANKING = 23, SMALL_CONTROL = 24, SMALL_CLOSE = 26;
    public static JavaPlugin plugin;
    private static Supplier<Filereader.ActivityConfig> activitySupplier;
    private static ChallengeCreator challengeCreator;
    private static BattleManager battleManager;
    private static BossRegistry bosses;
    private static RewardService rewardService;
    private static TaShopMenu shopMenu;

    private enum Page { MAIN, ATTEMPTS, ITEMS, OPERATIONS, RANKING }

    private static final class Holder implements InventoryHolder {
        private final UUID player;
        private final Page page;
        private final int pageNumber;
        private final UUID subject;
        private final int returnPage;
        private final boolean mockMode;
        private final List<String> actions = new ArrayList<>();
        private final Map<String, Integer> skillPages = new HashMap<>();
        private Inventory inventory;
        private Holder(UUID player, Page page, int pageNumber, UUID subject, int returnPage, boolean mockMode) {
            this.player = player; this.page = page; this.pageNumber = pageNumber;
            this.subject = subject; this.returnPage = returnPage; this.mockMode = mockMode;
        }
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private tamenu() {}

    public static void init(JavaPlugin owner, Supplier<Filereader.ActivityConfig> supplier, ChallengeCreator creator,
                            BattleManager manager, RewardService rewards, TaShopMenu shop) {
        plugin = owner; activitySupplier = supplier; challengeCreator = creator; battleManager = manager;
        rewardService = rewards; shopMenu = shop;
        bosses = new BossRegistry();
        owner.getServer().getPluginManager().registerEvents(new Listener(shop), owner);
    }

    /** 正在挑战或模拟战的玩家直接打开操作页面；其他玩家进入难度选择页面。 */
    public static void open(Player player) {
        try {
            if (battleManager.hasMockSession(player.getUniqueId())
                    || Datamanager.findActiveChallenge(player.getUniqueId()).isPresent()) {
                operations(player);
            } else {
                main(player, false);
            }
        } catch (SQLException exception) { report(player, exception); }
    }

    private static void report(Player player, SQLException exception) {
        plugin.getLogger().log(Level.SEVERE, "读取总力战菜单数据失败", exception);
        player.sendMessage(line("<#ffb4a8>总力战数据暂时无法读取，请稍后再试。"));
    }

    private static void show(Player player, Page page, int index, UUID subject, int returnPage, String attemptId) {
        show(player, page, index, subject, returnPage, attemptId, false);
    }

    private static void show(Player player, Page page, int index, UUID subject, int returnPage, String attemptId, boolean mockMode) {
        try {
            switch (page) {
                case MAIN -> main(player, mockMode);
                case OPERATIONS -> operations(player);
                case ATTEMPTS -> attemptList(player, index, subject, returnPage);
                case ITEMS -> attemptItems(player, subject, index, returnPage, attemptId);
                case RANKING -> ranking(player, index);
            }
        } catch (SQLException exception) { report(player, exception); }
    }

    /** 三行用于主页和操作页，其余页面使用六行以容纳记录和装备。 */
    private static Holder inventory(Player player, Page page, int index, UUID subject, int returnPage, String title) {
        return inventory(player, page, index, subject, returnPage, false, title);
    }

    private static Holder inventory(Player player, Page page, int index, UUID subject, int returnPage, boolean mockMode, String title) {
        Holder holder = new Holder(player.getUniqueId(), page, index, subject, returnPage, mockMode);
        int size = page == Page.MAIN || page == Page.OPERATIONS ? 27 : 54;
        holder.inventory = Bukkit.createInventory(holder, size, line("<#b8ffde>" + title));
        ItemStack border = icon(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 9; i++) {
            holder.inventory.setItem(i, border);
            holder.inventory.setItem(size - 9 + i, border);
        }
        for (int row = 1; row < size / 9 - 1; row++) {
            holder.inventory.setItem(row * 9, border);
            holder.inventory.setItem(row * 9 + 8, border);
        }
        holder.inventory.setItem(size - 1, icon(Material.BARRIER, "<#ffb4a8>关闭"));
        return holder;
    }

    private static void main(Player player, boolean mockMode) throws SQLException {
        Filereader.ActivityConfig activity = activitySupplier.get();
        Instant now = Instant.now();
        Instant end = activity.start().plusSeconds(7L * 24 * 60 * 60);
        boolean active = !now.isBefore(activity.start()) && now.isBefore(end);
        var current = Datamanager.findActiveChallenge(player.getUniqueId());
        var mockSession = battleManager.findMockSession(player.getUniqueId());
        var score = Datamanager.bestScore(player.getUniqueId(), activity.id());
        int highestCleared = Datamanager.highestClearedDifficulty(player.getUniqueId(), activity.id());
        int unlocked = highestCleared + 1;
        java.util.Set<String> clearedToday = active
                ? Datamanager.clearedDifficultiesOnDay(player.getUniqueId(), activity.id(), now)
                : java.util.Set.of();
        Integer tickets = active ? Datamanager.remainingTickets(player.getUniqueId(), activity.id(), now) : null;
        long coins = Datamanager.coinBalance(player.getUniqueId());
        String bossDisplayName = bosses.find(activity.bossId()).map(AssaultBoss::displayName).orElse(activity.bossId());
        Holder holder = inventory(player, Page.MAIN, 0, null, 0, mockMode, mockMode ? "总力战 · 模拟战" : "总力战");
        holder.inventory.setItem(INFO, icon(Material.NETHER_STAR, "<#b8ffde>" + escape(activity.name()),
                "<#aab8b0>Boss：<#ffffff>" + escape(bossDisplayName),
                "<#aab8b0>活动：" + (active ? "<#b8ffde>进行中" : now.isBefore(activity.start()) ? "<#ffd166>尚未开始" : "<#ffb4a8>已结束"),
                "<#aab8b0>开始：<#ffffff>" + DATE.format(activity.start()) + " 北京时间",
                "<#aab8b0>结束：<#ffffff>" + DATE.format(end) + " 北京时间",
                "<#4a5c52>──────────────",
                "<#ffd166>战斗属性规则：",
                "<#aab8b0>· 防御类型<#ffffff>仅计算头盔槽位<#aab8b0>（无属性头盔受 Boss <#ffb4a8>2.0×<#aab8b0> 伤害）",
                "<#aab8b0>· 克制：<#ff595e>爆发<#aab8b0>→<#ff595e>轻  <#ffd166>贯穿<#aab8b0>→<#ffd166>重  <#4cc9f0>神秘<#aab8b0>→<#4cc9f0>特殊  <#c77dff>振动<#aab8b0>→<#c77dff>弹力",
                "<#aab8b0>· 倍率：克制 <#b8ffde>2.0×<#aab8b0> / 有效 <#ffd166>1.5×<#aab8b0> / 抵抗 <#829ab1>0.5×<#aab8b0>（无属性武器 <#829ab1>0.5×<#aab8b0>）"));
        holder.inventory.setItem(SMALL_BACK, icon(Material.EMERALD, "<#7ce8ff>总力战商店",
                "<#aab8b0>当前硬币：<#ffd166>" + coins + " " + RewardItemResolver.TA_COIN_SPRITE,
                "<#b8ffde>» 点击打开兑换商店"));
        holder.inventory.setItem(SMALL_STATUS, icon(Material.PAPER, "<#ffd166>挑战票",
                tickets == null ? "<#aab8b0>活动未开放" : "<#aab8b0>今日剩余：<#ffffff>" + tickets,
                "<#71877a>每日北京时间 04:00 刷新"));
        holder.inventory.setItem(SMALL_MODE, mockMode
                ? icon(Material.TARGET, "<#7ce8ff>当前模式：模拟战",
                    "<#aab8b0>不消耗挑战票，不计入成绩与奖励",
                    "<#aab8b0>仅限已解锁难度，保留装备检查与同局判重",
                    "<#b8ffde>» 点击切换为正式挑战")
                : icon(Material.DIAMOND_SWORD, "<#ffd166>当前模式：正式挑战",
                    "<#aab8b0>消耗 1 张挑战票，计入成绩并可领取奖励",
                    "<#b8ffde>» 点击切换为模拟战"));
        holder.inventory.setItem(SMALL_RECORD, score.isPresent()
                ? icon(Material.WRITABLE_BOOK, "<#ffd166>本期最佳成绩", "<#aab8b0>难度：<#ffffff>" + escape(difficultyName(score.get().difficultyOrder())),
                    "<#aab8b0>用时：<#ffffff>" + duration(score.get().battleMillis()), "<#b8ffde>» 点击查看出战记录")
                : icon(Material.BOOK, "<#ffd166>本期最佳成绩", "<#71877a>尚无通关成绩"));
        holder.inventory.setItem(SMALL_RANKING, icon(Material.GOLD_INGOT, "<#ffd166>本期排行榜",
                "<#aab8b0>查看全服排名、出战记录与排行奖励",
                "<#b8ffde>» 点击查看排行榜"));
        holder.inventory.setItem(SMALL_CONTROL, (current.isPresent() || mockSession.isPresent())
                ? icon(Material.CLOCK, mockSession.isPresent() ? "<#7ce8ff>当前模拟战" : "<#ffd166>当前挑战", "<#b8ffde>» 点击查看操作")
                : icon(Material.CLOCK, "<#aab8b0>当前没有挑战", "<#71877a>选择已解锁的难度创建挑战"));
        // 七个内置难度恰好放在中间一行，不再显示页码。
        for (int i = 0; i < activity.difficulties().size() && i < 7; i++) {
            String difficulty = activity.difficulties().get(i);
            boolean available = i <= unlocked;
            boolean canSweep = !mockMode && clearedToday.contains(difficulty);
            holder.inventory.setItem(10 + i, difficultyIcon(player.getUniqueId(), activity, difficulty, available, canSweep, mockMode, 0));
            holder.actions.add(difficulty);
        }
        player.openInventory(holder.inventory);
    }

    /** 每个难度图标单独保存技能页码，数值始终来自该 Boss 的实际难度数据。 */
    private static ItemStack difficultyIcon(UUID playerId, Filereader.ActivityConfig activity, String difficulty,
                                            boolean available, boolean cleared, boolean mockMode, int requestedPage) {
        List<String> lore = new ArrayList<>();
        var boss = bosses.find(activity.bossId());
        if (boss.isPresent()) {
            AssaultBoss definition = boss.get();
            lore.add("<#aab8b0>Boss：<#ffffff>" + escape(definition.displayName()));
            lore.add("<#aab8b0>最大血量：<#ffffff>" + definition.attributes(difficulty).health());
            var combat = definition.combatAttributes(difficulty);
            var bossAtk = definition.bossAttack(difficulty);
            lore.add("<#aab8b0>攻击类型：<#ffffff>" + escape(bossAtk.type().displayName()));
            lore.add("<#aab8b0>防御类型：<#ffffff>" + escape(combat.type().displayName()));
            lore.add("<#aab8b0>Boss 暴击：<#ffffff>" + Math.round(bossAtk.criticalChance() * 100) + "% <#aab8b0>（倍率 <#ffffff>"
                    + Math.round(bossAtk.criticalMultiplier() * 100) + "%<#aab8b0>）");
            lore.add("<#aab8b0>暴击抗性：<#ffffff>" + Math.round(combat.criticalResistance() * 100) + "%　<#aab8b0>闪避率：<#ffffff>"
                    + Math.round(combat.dodgeChance() * 100) + "%　<#aab8b0>基础减伤：<#ffffff>" + combat.flatDamageReduction());
            lore.add("<#aab8b0>伤害浮动：<#ffffff>80%~105%（可由安定值提升）");
            List<AssaultBoss.SkillInfo> skills = definition.skillInfo(difficulty);
            if (!skills.isEmpty()) {
                int page = Math.floorMod(requestedPage, skills.size());
                var skill = skills.get(page);
                lore.add("<#ffd166>技能 " + (page + 1) + "/" + skills.size() + "：" + escape(skill.name()));
                lore.add("<#aab8b0>" + escape(skill.description()));
                for (String detail : skill.details()) lore.add("<#aab8b0>" + escape(detail));
                lore.add("<#71877a>Shift 左键：下一技能　Shift 右键：上一技能");
            } else lore.add("<#71877a>该 Boss 暂无技能说明");
        } else lore.add("<#ffb4a8>Boss 尚未注册");
        if (!mockMode && rewardService != null) {
            RewardBundle clear = rewardService.config().clearReward(difficulty);
            RewardBundle first = rewardService.config().firstClearReward(difficulty);
            if (!clear.isEmpty()) {
                lore.add("<#aab8b0>通关奖励：" + formatRewardSummary(clear));
            }
            if (!first.isEmpty()) {
                boolean claimed = rewardService.hasClaimedFirstClear(playerId, difficulty);
                lore.add("<#aab8b0>本期首通：" + (claimed ? "<#71877a>已领取" : "<#b8ffde>未领取（" + formatRewardSummary(first) + "<#b8ffde>）"));
            }
        }
        if (mockMode) {
            lore.add(available ? "<#7ce8ff>【模拟战】已解锁，左键准备模拟战（不扣票）" : "<#ffb4a8>通关上一难度后解锁");
        } else {
            lore.add(available ? "<#b8ffde>已解锁，左键准备挑战" : "<#ffb4a8>通关上一难度后解锁");
            if (cleared) {
                lore.add("<#7ce8ff>右键：消耗 1 张票快速扫荡（发放单次通关奖励）");
            }
        }
        return icon(available ? (mockMode ? Material.WOODEN_SWORD : Material.IRON_SWORD) : Material.GRAY_DYE,
                (available ? (mockMode ? "<#7ce8ff>" : "<#ffd166>") : "<#71877a>") + escape(difficulty), lore.toArray(String[]::new));
    }

    private static void operations(Player player) throws SQLException {
        var mockSession = battleManager.findMockSession(player.getUniqueId());
        if (mockSession.isPresent()) {
            var mock = mockSession.get();
            Holder holder = inventory(player, Page.OPERATIONS, 0, null, 0, true, "模拟战操作");
            holder.inventory.setItem(INFO, icon(Material.CLOCK, "<#7ce8ff>当前模拟战",
                    "<#aab8b0>难度：<#ffffff>" + escape(mock.difficulty()),
                    "<#aab8b0>状态：<#ffffff>" + (mock.battling() ? "出战中" : "准备中"),
                    "<#aab8b0>剩余时间：<#ffffff>" + duration(Math.max(0, mock.expiresAt() - System.currentTimeMillis()))));
            holder.inventory.setItem(10, icon(Material.ENDER_PEARL, "<#7ce8ff>继续模拟战"));
            holder.inventory.setItem(12, icon(Material.OAK_DOOR, "<#ffd166>退出本次出战", "<#aab8b0>保留本次模拟进度"));
            holder.inventory.setItem(14, icon(Material.CLOCK, "<#ffd166>重置本次出战", "<#aab8b0>回退至上次保存的模拟进度"));
            holder.inventory.setItem(16, icon(Material.BARRIER, "<#ffb4a8>结束模拟战", "<#aab8b0>结束模拟战并清理临时世界"));
            holder.inventory.setItem(SMALL_BACK, icon(Material.ARROW, "<#b8ffde>返回总力战"));
            player.openInventory(holder.inventory);
            return;
        }
        var current = Datamanager.findActiveChallenge(player.getUniqueId());
        if (current.isEmpty()) { main(player, false); return; }
        Holder holder = inventory(player, Page.OPERATIONS, 0, null, 0, false, "挑战操作");
        holder.inventory.setItem(INFO, icon(Material.CLOCK, "<#ffd166>当前挑战",
                "<#aab8b0>难度：<#ffffff>" + escape(current.get().difficulty()),
                "<#aab8b0>状态：<#ffffff>" + (current.get().status().equals("BATTLING") ? "出战中" : "准备中"),
                "<#aab8b0>剩余时间：<#ffffff>" + duration(Math.max(0, current.get().expiresAt() - System.currentTimeMillis()))));
        holder.inventory.setItem(10, icon(Material.ENDER_PEARL, "<#ffd166>继续挑战"));
        holder.inventory.setItem(12, icon(Material.OAK_DOOR, "<#ffd166>退出本次出战", "<#aab8b0>保留本次进度"));
        holder.inventory.setItem(14, icon(Material.CLOCK, "<#ffd166>重置本次出战", "<#aab8b0>回退至上次保存的进度"));
        holder.inventory.setItem(16, icon(Material.BARRIER, "<#ffb4a8>放弃挑战", "<#aab8b0>结束挑战并消耗本张票"));
        holder.inventory.setItem(SMALL_BACK, icon(Material.ARROW, "<#b8ffde>返回总力战"));
        player.openInventory(holder.inventory);
    }

    private static void ranking(Player player, int requestedPage) throws SQLException {
        Filereader.ActivityConfig activity = activitySupplier.get();
        List<TotalAssaultStorage.RankingEntry> entries = Datamanager.ranking(activity.id());
        int pages = pageCount(entries.size());
        int page = Math.max(0, Math.min(requestedPage, pages - 1));
        Holder holder = inventory(player, Page.RANKING, page, null, 0, "本期总力战排行榜");
        holder.inventory.setItem(INFO, icon(Material.GOLD_INGOT, "<#ffd166>本期排行榜", "<#aab8b0>按最佳得分从高到低排列", "<#aab8b0>点击玩家查看出战记录"));
        int start = page * CONTENT.length;
        for (int i = start; i < Math.min(start + CONTENT.length, entries.size()); i++) {
            var entry = entries.get(i);
            String name = Bukkit.getOfflinePlayer(entry.player()).getName();
            if (name == null) name = entry.player().toString();
            holder.actions.add(entry.player().toString());
            holder.inventory.setItem(CONTENT[i - start], icon(Material.PLAYER_HEAD,
                    "<#ffd166>第 " + (i + 1) + " 名 · " + escape(name),
                    "<#aab8b0>难度：<#ffffff>" + escape(entry.difficulty().toUpperCase(Locale.ROOT)),
                    "<#aab8b0>得分：<#ffffff>" + entry.score(), "<#aab8b0>用时：<#ffffff>" + duration(entry.battleMillis()),
                    "<#b8ffde>» 点击查看出战记录"));
        }
        holder.inventory.setItem(BACK, icon(Material.ARROW, "<#b8ffde>返回总力战"));
        if (rewardService != null) {
            holder.inventory.setItem(RANK_REWARDS, rankRewardsIcon(rewardService.config().rankTiers()));
        }
        pagination(holder, page, pages);
        player.openInventory(holder.inventory);
    }

    private static ItemStack rankRewardsIcon(List<RewardConfig.RankTier> tiers) {
        List<String> lore = new ArrayList<>();
        if (tiers.isEmpty()) {
            lore.add("<#71877a>本期未配置排行奖励");
        } else {
            int previousMaxRank = 0;
            for (RewardConfig.RankTier tier : tiers) {
                String range = formatTierRange(tier, previousMaxRank);
                if (tier.maxRank() > previousMaxRank) previousMaxRank = tier.maxRank();
                String summary = tier.reward().isEmpty() ? "<#71877a>无奖励" : formatRewardSummary(tier.reward());
                lore.add(tier.displayName() + " <#aab8b0>(" + range + ")：" + summary);
            }
        }
        return icon(Material.CHEST, "<#ffd166>排行奖励预览", lore.toArray(String[]::new));
    }

    private static String formatTierRange(RewardConfig.RankTier tier, int previousMaxRank) {
        if (tier.maxRank() > 0) {
            int start = previousMaxRank + 1;
            return start >= tier.maxRank()
                    ? "第 " + tier.maxRank() + " 名"
                    : "第 " + start + "~" + tier.maxRank() + " 名";
        }
        if (tier.maxPercent() > 0.0) {
            String pct = tier.maxPercent() == Math.rint(tier.maxPercent())
                    ? String.valueOf((long) tier.maxPercent())
                    : String.format(Locale.ROOT, "%.1f", tier.maxPercent());
            return "前 " + pct + "%";
        }
        return "其余参与玩家";
    }

    private static void attemptList(Player player, int requestedPage, UUID subject, int rankingPage) throws SQLException {
        Filereader.ActivityConfig activity = activitySupplier.get();
        UUID target = subject == null ? player.getUniqueId() : subject;
        var score = Datamanager.bestScore(target, activity.id());
        if (score.isEmpty()) { ranking(player, Math.max(0, rankingPage)); return; }
        List<TotalAssaultStorage.Attempt> saved = Datamanager.attempts(score.get().challengeId()).stream()
                .filter(attempt -> attempt.status().equals("SAVED")).toList();
        int pages = pageCount(saved.size());
        int page = Math.max(0, Math.min(requestedPage, pages - 1));
        Holder holder = inventory(player, Page.ATTEMPTS, page, target, rankingPage, "最佳成绩 · 出战记录");
        String name = Bukkit.getOfflinePlayer(target).getName();
        if (name == null) name = target.toString();
        holder.inventory.setItem(INFO, icon(Material.WRITABLE_BOOK, "<#ffd166>" + escape(name) + " 的最佳成绩",
                "<#aab8b0>难度：<#ffffff>" + escape(difficultyName(score.get().difficultyOrder())),
                "<#aab8b0>累计用时：<#ffffff>" + duration(score.get().battleMillis()),
                "<#aab8b0>完成时间：<#ffffff>" + DATE.format(Instant.ofEpochMilli(score.get().achievedAt()))));
        int start = page * CONTENT.length;
        for (int i = start; i < Math.min(start + CONTENT.length, saved.size()); i++) {
            var attempt = saved.get(i);
            holder.actions.add(attempt.id());
            holder.inventory.setItem(CONTENT[i - start], icon(Material.PAPER, "<#ffd166>第 " + attempt.number() + " 次出战",
                    "<#aab8b0>用时：<#ffffff>" + duration(attempt.battleMillis()),
                    "<#aab8b0>Boss 剩余血量：<#ffffff>" + attempt.bossHealthAfter(), "<#b8ffde>» 点击查看进场物品"));
        }
        holder.inventory.setItem(BACK, icon(Material.ARROW, rankingPage < 0 ? "<#b8ffde>返回总力战" : "<#b8ffde>返回排行榜"));
        pagination(holder, page, pages);
        player.openInventory(holder.inventory);
    }

    private static void attemptItems(Player player, UUID subject, int attemptPage, int rankingPage, String attemptId) throws SQLException {
        if (subject == null || attemptId == null) { main(player, false); return; }
        // 重新检查目标玩家当前最佳成绩，避免使用过期的菜单打开其他挑战的记录。
        var score = Datamanager.bestScore(subject, activitySupplier.get().id());
        if (score.isEmpty() || Datamanager.attempts(score.get().challengeId()).stream()
                .noneMatch(a -> a.id().equals(attemptId) && a.status().equals("SAVED"))) {
            attemptList(player, 0, subject, rankingPage); return;
        }
        Holder holder = inventory(player, Page.ITEMS, attemptPage, subject, rankingPage, "出战 · 进场物品");
        holder.inventory.setItem(INFO, icon(Material.CHEST, "<#ffd166>进场物品快照", "<#aab8b0>显示进场时的物品和数量"));
        String[] names = {"HEAD", "CHEST", "LEGS", "FEET", "MAIN_HAND", "OFF_HAND", "HOTBAR_2", "HOTBAR_3", "HOTBAR_4", "HOTBAR_5"};
        String[] labels = {"头盔", "胸甲", "护腿", "靴子", "主手", "副手", "快捷栏第 2 格", "快捷栏第 3 格", "快捷栏第 4 格", "快捷栏第 5 格"};
        // 与示意图一致：护甲在左侧竖排，主副手在中间，四个辅助槽在右侧竖排。
        int[] slots = {10, 19, 28, 37, 12, 39, 15, 24, 33, 42};
        for (int i = 0; i < names.length; i++) holder.inventory.setItem(slots[i], icon(Material.GRAY_STAINED_GLASS_PANE, "<#71877a>" + labels[i] + "：空"));
        for (TotalAssaultStorage.AttemptItem item : Datamanager.attemptItems(attemptId)) {
            for (int i = 0; i < names.length; i++) {
                if (!names[i].equals(item.slot())) continue;
                try {
                    ItemStack display = ItemStack.deserializeBytes(item.snapshot());
                    ItemMeta meta = display.getItemMeta();
                    if (meta != null) {
                        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
                        lore.add(line("<#71877a>进场位置：" + labels[i]));
                        meta.lore(lore); display.setItemMeta(meta);
                    }
                    holder.inventory.setItem(slots[i], display);
                } catch (RuntimeException exception) {
                    plugin.getLogger().log(Level.WARNING, "无法读取总力战物品快照", exception);
                    holder.inventory.setItem(slots[i], icon(Material.BARRIER, "<#ffb4a8>" + labels[i] + "：无法读取"));
                }
                break;
            }
        }
        holder.inventory.setItem(BACK, icon(Material.ARROW, "<#b8ffde>返回出战记录"));
        player.openInventory(holder.inventory);
    }

    private static void pagination(Holder holder, int page, int pages) {
        if (page > 0) holder.inventory.setItem(PREVIOUS, icon(Material.ARROW, "<#b8ffde>上一页"));
        if (page + 1 < pages) holder.inventory.setItem(NEXT, icon(Material.ARROW, "<#b8ffde>下一页"));
        holder.inventory.setItem(47, icon(Material.MAP, "<#aab8b0>第 " + (page + 1) + " / " + pages + " 页"));
    }

    static void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.player.equals(player.getUniqueId())) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= holder.inventory.getSize()) return;
        if (holder.page == Page.MAIN && slot >= 10 && slot <= 16
                && (event.getClick() == ClickType.SHIFT_LEFT || event.getClick() == ClickType.SHIFT_RIGHT)) {
            int index = slot - 10;
            if (index >= holder.actions.size()) return;
            String difficulty = holder.actions.get(index);
            Filereader.ActivityConfig activity = activitySupplier.get();
            var definition = bosses.find(activity.bossId());
            if (definition.isEmpty()) return;
            int count = definition.get().skillInfo(difficulty).size();
            if (count == 0) return;
            int delta = event.getClick() == ClickType.SHIFT_LEFT ? 1 : -1;
            int page = Math.floorMod(holder.skillPages.getOrDefault(difficulty, 0) + delta, count);
            holder.skillPages.put(difficulty, page);
            ItemStack previous = holder.inventory.getItem(slot);
            boolean available = previous != null && previous.getType() != Material.GRAY_DYE;
            boolean canSweep = false;
            if (!holder.mockMode) {
                try {
                    canSweep = Datamanager.clearedDifficultiesOnDay(player.getUniqueId(), activity.id(), Instant.now()).contains(difficulty);
                } catch (SQLException ignored) { }
            }
            holder.inventory.setItem(slot, difficultyIcon(player.getUniqueId(), activity, difficulty, available, canSweep, holder.mockMode, page));
            return;
        }
        if (holder.page == Page.MAIN && !holder.mockMode && slot >= 10 && slot <= 16 && event.getClick() == ClickType.RIGHT) {
            int i = slot - 10;
            if (i < holder.actions.size() && rewardService != null) {
                String difficulty = holder.actions.get(i);
                later(player, () -> {
                    rewardService.sweep(player, difficulty);
                    open(player);
                });
            }
            return;
        }
        if (event.getClick() != ClickType.LEFT) return;
        boolean small = holder.page == Page.MAIN || holder.page == Page.OPERATIONS;
        if (slot == (small ? SMALL_CLOSE : CLOSE)) { later(player, player::closeInventory); return; }
        if (small && slot == SMALL_BACK && holder.page == Page.OPERATIONS) { later(player, () -> show(player, Page.MAIN, 0, null, 0, null, holder.mockMode)); return; }
        if (!small && slot == BACK) {
            if (holder.page == Page.ITEMS) later(player, () -> show(player, Page.ATTEMPTS, holder.pageNumber, holder.subject, holder.returnPage, null));
            else if (holder.page == Page.ATTEMPTS && holder.returnPage >= 0) later(player, () -> show(player, Page.RANKING, holder.returnPage, null, 0, null));
            else later(player, () -> show(player, Page.MAIN, 0, null, 0, null));
            return;
        }
        if (!small && (slot == PREVIOUS || slot == NEXT)) {
            ItemStack item = holder.inventory.getItem(slot);
            if (item != null && item.getType() == Material.ARROW) {
                int page = holder.pageNumber + (slot == PREVIOUS ? -1 : 1);
                later(player, () -> show(player, holder.page, page, holder.subject, holder.returnPage, null));
            }
            return;
        }
        if (holder.page == Page.MAIN && slot == SMALL_BACK && shopMenu != null) { later(player, () -> shopMenu.open(player)); return; }
        if (holder.page == Page.MAIN && slot == SMALL_MODE) { later(player, () -> show(player, Page.MAIN, 0, null, 0, null, !holder.mockMode)); return; }
        if (holder.page == Page.MAIN && slot == SMALL_RECORD) {
            later(player, () -> {
                try {
                    if (Datamanager.bestScore(player.getUniqueId(), activitySupplier.get().id()).isPresent()) {
                        attemptList(player, 0, player.getUniqueId(), -1);
                    }
                } catch (SQLException exception) { report(player, exception); }
            });
            return;
        }
        if (holder.page == Page.MAIN && slot == SMALL_RANKING) { later(player, () -> show(player, Page.RANKING, 0, null, 0, null)); return; }
        if (holder.page == Page.MAIN && slot == SMALL_CONTROL) { later(player, () -> show(player, Page.OPERATIONS, 0, null, 0, null)); return; }
        if (holder.page == Page.OPERATIONS && (slot == 10 || slot == 12 || slot == 14 || slot == 16)) {
            later(player, () -> {
                player.closeInventory();
                switch (slot) {
                    case 10 -> battleManager.enter(player);
                    case 12 -> battleManager.exit(player);
                    case 14 -> battleManager.reset(player);
                    case 16 -> battleManager.giveUp(player);
                    default -> { }
                }
            });
            return;
        }
        if (holder.page == Page.MAIN && slot >= 10 && slot <= 16) {
            int i = slot - 10;
            if (i < holder.actions.size()) {
                String difficulty = holder.actions.get(i);
                later(player, () -> {
                    if (holder.mockMode) challengeCreator.startMock(player, difficulty);
                    else challengeCreator.start(player, difficulty);
                });
            }
            return;
        }
        for (int i = 0; i < CONTENT.length && i < holder.actions.size(); i++) {
            if (slot != CONTENT[i]) continue;
            String action = holder.actions.get(i);
            if (holder.page == Page.ATTEMPTS) later(player, () -> show(player, Page.ITEMS, holder.pageNumber, holder.subject, holder.returnPage, action));
            else if (holder.page == Page.RANKING) later(player, () -> show(player, Page.ATTEMPTS, 0, UUID.fromString(action), holder.pageNumber, null));
            return;
        }
    }

    static void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder holder
                && event.getRawSlots().stream().anyMatch(slot -> slot < holder.inventory.getSize())) event.setCancelled(true);
    }
    private static void later(Player player, Runnable action) { Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) action.run(); }); }
    private static int pageCount(int count) { return Math.max(1, (count + CONTENT.length - 1) / CONTENT.length); }
    private static String difficultyName(int order) {
        List<String> list = activitySupplier.get().difficulties();
        return order >= 0 && order < list.size() ? list.get(order) : "未知难度";
    }
    private static String duration(long millis) {
        long value = Math.max(0, millis), seconds = value / 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", seconds / 3600, seconds / 60 % 60, seconds % 60, value % 1000);
    }
    private static String escape(String text) { return MINI.escapeTags(text); }
    private static String formatRewardSummary(RewardBundle bundle) {
        List<String> parts = new ArrayList<>();
        if (bundle.taCoins() > 0L) parts.add("<#7ce8ff>" + bundle.taCoins() + " " + RewardItemResolver.TA_COIN_SPRITE);
        if (bundle.money() > 0.0) {
            String money = bundle.money() == Math.rint(bundle.money())
                    ? String.valueOf((long) bundle.money())
                    : String.format(Locale.ROOT, "%.2f", bundle.money());
            parts.add("<#ffd166>" + money + " " + RewardItemResolver.MONEY_SPRITE);
        }
        if (!bundle.items().isEmpty()) {
            String items = bundle.items().stream()
                    .map(RewardItemResolver::describeCompactWithSprite)
                    .collect(java.util.stream.Collectors.joining(" "));
            parts.add(items);
        }
        return String.join(" <#aab8b0>+ ", parts);
    }
    private static Component line(String text) { return MINI.deserialize("<!i>" + text); }
    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material); ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name)); meta.lore(java.util.Arrays.stream(lore).map(tamenu::line).toList()); item.setItemMeta(meta);
        return item;
    }
    public static void closeOpenMenus() {
        for (Player player : Bukkit.getOnlinePlayers()) if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) player.closeInventory();
    }

    public static void shutdown() {
        closeOpenMenus();
        activitySupplier = null; challengeCreator = null; battleManager = null; bosses = null; rewardService = null; shopMenu = null; plugin = null;
    }
}
