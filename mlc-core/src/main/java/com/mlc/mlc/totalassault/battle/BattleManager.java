package com.mlc.mlc.totalassault.battle;

import com.mlc.mlc.Task;
import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.combat.DamageCalculator;
import com.mlc.mlc.combat.EquipmentAttributes;
import com.mlc.mlc.totalassault.accessory.AccessoryEffects;
import com.mlc.mlc.mlcmain.damageindicator.DamageIndicatorService;
import com.mlc.mlc.totalassault.boss.AssaultBoss;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.BossRegistry;
import com.mlc.mlc.totalassault.world.Worldmanager;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.data.Datamanager;
import com.mlc.mlc.totalassault.data.Filereader;
import com.mlc.mlc.totalassault.data.TotalAssaultStorage;
import com.mlc.mlc.totalassault.data.difficulties;
import com.mlc.mlc.totalassault.menu.tamenu;
import com.mlc.mlc.totalassault.reward.RewardService;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.Location;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.logging.Level;

/** 管理单次出战、计时、模拟战会话以及退出时的保存和回退。 */
public final class BattleManager implements Listener {
    private static final long ACTIVITY_DURATION_SECONDS = 7L * 24 * 60 * 60;
    private static final long CHALLENGE_DURATION_MILLIS = 60L * 60 * 1000;
    private static final long ATTEMPT_DURATION_MILLIS = 240_000L;

    private final JavaPlugin plugin;
    private final Supplier<Filereader.ActivityConfig> activitySupplier;
    private final BossRegistry bosses;
    private final RewardService rewardService;
    private final NamespacedKey controlKey;
    private final EquipmentAttributes equipmentAttributes;
    private final AccessoryEffects accessoryEffects;
    /** 记录伤害事件的暴击眩晕倍率，供最终有效伤害触发眩晕使用。 */
    private final Map<EntityDamageByEntityEvent, Double> criticalHits = new java.util.IdentityHashMap<>();
    private final Map<UUID, Battle> battles = new HashMap<>();
    private final Map<UUID, MockSession> mockSessions = new HashMap<>();
    private final Set<UUID> internalTeleports = new java.util.HashSet<>();
    private final Set<UUID> returnToLobby = new java.util.HashSet<>();
    private final Map<UUID, Intro> intros = new HashMap<>();
    private final Set<UUID> internalCameraChanges = new java.util.HashSet<>();

    /** 供菜单查询模拟战状态，避免暴露内部可变对象。 */
    public record MockSessionInfo(String difficulty, boolean battling, long expiresAt) {}

    private static final class MockSession {
        final Filereader.ActivityConfig activity;
        final String difficulty;
        final String worldName;
        final long expiresAt;
        double savedBossHealth;
        long savedBattleMillis;
        String savedBossStateJson;
        final Set<String> usedIdentities = new HashSet<>();
        final Set<String> savedAttemptIds = new HashSet<>();
        boolean battling;

        MockSession(Filereader.ActivityConfig activity, String difficulty, String worldName, long expiresAt, double maxHealth) {
            this.activity = activity;
            this.difficulty = difficulty;
            this.worldName = worldName;
            this.expiresAt = expiresAt;
            this.savedBossHealth = maxHealth;
        }
    }

    private record Battle(TotalAssaultStorage.Challenge challenge, MockSession mockSession,
                          Filereader.ActivityConfig battleActivity, String difficulty, long expiresAt,
                          long savedBattleMillis, String attemptId, BossHandle boss, long startNanos,
                          GameMode originalMode, int originalMaximumNoDamageTicks,
                          Set<String> identities, Set<String> mockUsedKeys, BattleSidebar sidebar) {}

    /** 入场镜头只存在于本次出战内，不参与持久化。 */
    private static final class Intro {
        final ItemDisplay camera;
        final Location playerSpawn;
        final String savedStateJson;
        final AssaultBoss.IntroConfig config;
        BukkitTask task;
        int segment;
        int tick;
        int titleTicks;
        boolean attached;
        int trackingWaitTicks;
        int nextCameraUpdate;
        Intro(ItemDisplay camera, Location playerSpawn, String savedStateJson, AssaultBoss.IntroConfig config) {
            this.camera = camera; this.playerSpawn = playerSpawn; this.savedStateJson = savedStateJson; this.config = config;
        }
    }

    public BattleManager(JavaPlugin plugin, Supplier<Filereader.ActivityConfig> activitySupplier, BossRegistry bosses) {
        this(plugin, activitySupplier, bosses, null);
    }

    public BattleManager(JavaPlugin plugin, Supplier<Filereader.ActivityConfig> activitySupplier, BossRegistry bosses, RewardService rewardService) {
        this.plugin = plugin;
        this.activitySupplier = activitySupplier;
        this.bosses = bosses;
        this.rewardService = rewardService;
        this.controlKey = new NamespacedKey(plugin, "totalassault_control");
        this.equipmentAttributes = new EquipmentAttributes(plugin);
        this.accessoryEffects = new AccessoryEffects(plugin);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean isBattling(UUID playerId) {
        return battles.containsKey(playerId);
    }

    public boolean hasMockSession(UUID playerId) {
        return mockSessions.containsKey(playerId);
    }

    public Optional<MockSessionInfo> findMockSession(UUID playerId) {
        MockSession session = mockSessions.get(playerId);
        if (session == null) return Optional.empty();
        return Optional.of(new MockSessionInfo(session.difficulty, session.battling, session.expiresAt));
    }

    public void registerMockSession(Player player, Filereader.ActivityConfig sessionActivity,
                                    String difficulty, String worldName, double maxHealth) {
        mockSessions.put(player.getUniqueId(), new MockSession(
                sessionActivity, difficulty, worldName, System.currentTimeMillis() + CHALLENGE_DURATION_MILLIS, maxHealth));
    }

    /** 从准备状态进入一次出战（支持正式挑战与模拟战）；失败时回退状态。 */
    public void enter(Player player) {
        if (battles.containsKey(player.getUniqueId())) { player.sendMessage(TaText.line("<#b8ffde>你正在出战。")); return; }
        MockSession mock = mockSessions.get(player.getUniqueId());
        if (mock != null) {
            enterMock(player, mock);
            return;
        }
        String attemptId = UUID.randomUUID().toString();
        TotalAssaultStorage.Challenge challenge = null;
        BossHandle boss = null;
        BattleSidebar sidebar = null;
        GameMode original = player.getGameMode();
        int originalMaximumNoDamageTicks = player.getMaximumNoDamageTicks();
        boolean started = false;
        boolean moved = false;
        try {
            Filereader.ActivityConfig activity = activitySupplier.get();
            challenge = Datamanager.findActiveChallenge(player.getUniqueId()).orElse(null);
            if (challenge == null || !challenge.status().equals("PREPARING")) { player.sendMessage(TaText.line("<#b8ffde>当前没有可以进入的挑战。")); return; }
            // 不能用当前活动的 Boss 接管其他活动遗留的挑战。
            if (!challenge.activityId().equals(activity.id())) { player.sendMessage(TaText.line("<#ffb4a8>当前挑战不属于本期活动。")); return; }
            AssaultBoss definition = bosses.find(activity.bossId()).orElse(null);
            if (definition == null) { player.sendMessage(TaText.line("<#ffb4a8>本期 Boss 尚未实现或配置有误，无法进入挑战。")); return; }
            World world = Bukkit.getWorld(challenge.worldName());
            if (world == null) { player.sendMessage(TaText.line("<#b8ffde>挑战世界未加载，请联系管理员。")); return; }
            Set<String> savedAttempts = new java.util.HashSet<>();
            for (TotalAssaultStorage.Attempt attempt : Datamanager.attempts(challenge.id())) {
                if ("SAVED".equals(attempt.status())) savedAttempts.add(attempt.id());
            }
            EquipmentCheck.Result result = EquipmentCheck.check(player, Datamanager.usedItemIdentities(challenge.id()), savedAttempts, definition, activity, plugin);
            if (!result.errors().isEmpty()) {
                player.sendMessage(TaText.line("<#b8ffde>无法进入挑战，请处理以下问题："));
                result.errors().forEach(error -> player.sendMessage(TaText.line("<#ffb4a8>" + TaText.escape(error))));
                return;
            }
            Filereader.ArenaConfig arena = Filereader.ArenaConfig.load(plugin);
            Datamanager.startAttempt(challenge.id(), attemptId, result.items(), Instant.now());
            started = true;
            // 标记指向本次出战；如果之后回退，数据库状态不会变为已保存，标记也不会造成禁用。
            EquipmentCheck.markEquipment(player, plugin, attemptId);
            player.setGameMode(GameMode.ADVENTURE);
            // 出战期间将受伤后的无敌时间设为零，避免连续命中被原版冷却抵消。
            player.setMaximumNoDamageTicks(0);
            player.setNoDamageTicks(0);
            if (!teleport(player, arena.playerSpawn().location(world))) throw new IllegalStateException("传送失败");
            moved = true;
            clearEffects(player);
            boss = definition.spawn(arena.bossSpawn().location(world), challenge.difficulty(), challenge.bossHealth());
            String bossStateJson = Datamanager.bossState(challenge.id());
            player.getInventory().setItem(8, controlItem());
            Optional<AssaultBoss.IntroConfig> introConfig = definition.intro().filter(cfg -> cfg.points().size() >= 2);
            long start = introConfig.isPresent() ? 0 : System.nanoTime();
            sidebar = new BattleSidebar(player, definition.displayName(), challenge.difficulty(), false);
            sidebar.update(ATTEMPT_DURATION_MILLIS, Math.max(0L, challenge.expiresAt() - System.currentTimeMillis()),
                    challenge.battleMillis(), introConfig.isPresent());
            battles.put(player.getUniqueId(), new Battle(challenge, null, activity, challenge.difficulty(),
                    challenge.expiresAt(), challenge.battleMillis(), attemptId, boss, start, original,
                    originalMaximumNoDamageTicks, Set.copyOf(result.identities()), Set.of(), sidebar));
            if (introConfig.isPresent()) {
                beginIntro(player, world, arena.playerSpawn().location(world), bossStateJson, introConfig.get());
            } else {
                boss.start(plugin, player, bossStateJson);
                player.sendMessage(TaText.line("<#b8ffde>出战开始，单次出战限时四分钟。"));
            }
        } catch (SQLException | RuntimeException exception) {
            clearIntro(player);
            if (sidebar != null) sidebar.remove();
            battles.remove(player.getUniqueId());
            if (boss != null) boss.remove();
            player.getInventory().setItem(8, null);
            player.setGameMode(original);
            player.setMaximumNoDamageTicks(originalMaximumNoDamageTicks);
            if (moved) returnToLobby(player);
            if (started && challenge != null) {
                try { Datamanager.rollbackAttempt(challenge.id(), Instant.now()); }
                catch (SQLException rollback) { exception.addSuppressed(rollback); }
            }
            plugin.getLogger().log(Level.SEVERE, "总力战入场失败"
                    + battleLogContext(player, challenge == null ? null : challenge.id(), attemptId), exception);
            player.sendMessage(TaText.line("<#b8ffde>无法进入出战，请稍后重试。"));
        }
    }

    private void enterMock(Player player, MockSession mock) {
        if (mock.battling) { player.sendMessage(TaText.line("<#b8ffde>你正在模拟战出战中。")); return; }
        long nowMs = System.currentTimeMillis();
        if (nowMs >= mock.expiresAt || !Instant.ofEpochMilli(nowMs).isBefore(mock.activity.start().plusSeconds(ACTIVITY_DURATION_SECONDS))) {
            expireMockSession(player.getUniqueId(), mock);
            player.sendMessage(TaText.line("<#b8ffde>模拟战已到期结束。"));
            return;
        }
        String attemptId = UUID.randomUUID().toString();
        BossHandle boss = null;
        BattleSidebar sidebar = null;
        GameMode original = player.getGameMode();
        int originalMaximumNoDamageTicks = player.getMaximumNoDamageTicks();
        boolean moved = false;
        try {
            AssaultBoss definition = bosses.find(mock.activity.bossId()).orElse(null);
            if (definition == null) { player.sendMessage(TaText.line("<#ffb4a8>本期 Boss 尚未实现或配置有误，无法进入模拟战。")); return; }
            World world = Bukkit.getWorld(mock.worldName);
            if (world == null) { player.sendMessage(TaText.line("<#ffb4a8>模拟战世界未加载，请重新开启模拟战。")); return; }
            EquipmentCheck.Result result = EquipmentCheck.check(player, mock.usedIdentities, mock.savedAttemptIds, definition, mock.activity, plugin);
            if (!result.errors().isEmpty()) {
                player.sendMessage(TaText.line("<#b8ffde>无法进入模拟战，请处理以下问题："));
                result.errors().forEach(error -> player.sendMessage(TaText.line("<#ffb4a8>" + TaText.escape(error))));
                return;
            }
            Set<String> usedKeys = new HashSet<>();
            for (TotalAssaultStorage.AttemptItem item : result.items()) {
                usedKeys.add(item.identityType() + ":" + item.identityValue());
            }
            Filereader.ArenaConfig arena = Filereader.ArenaConfig.load(plugin);
            EquipmentCheck.markEquipment(player, plugin, attemptId);
            player.setGameMode(GameMode.ADVENTURE);
            player.setMaximumNoDamageTicks(0);
            player.setNoDamageTicks(0);
            if (!teleport(player, arena.playerSpawn().location(world))) throw new IllegalStateException("传送失败");
            moved = true;
            clearEffects(player);
            boss = definition.spawn(arena.bossSpawn().location(world), mock.difficulty, mock.savedBossHealth);
            player.getInventory().setItem(8, controlItem());
            Optional<AssaultBoss.IntroConfig> introConfig = definition.intro().filter(cfg -> cfg.points().size() >= 2);
            long start = introConfig.isPresent() ? 0 : System.nanoTime();
            mock.battling = true;
            sidebar = new BattleSidebar(player, definition.displayName(), mock.difficulty, true);
            sidebar.update(ATTEMPT_DURATION_MILLIS, Math.max(0L, mock.expiresAt - System.currentTimeMillis()),
                    mock.savedBattleMillis, introConfig.isPresent());
            battles.put(player.getUniqueId(), new Battle(null, mock, mock.activity, mock.difficulty,
                    mock.expiresAt, mock.savedBattleMillis, attemptId, boss, start, original,
                    originalMaximumNoDamageTicks, Set.copyOf(result.identities()), Set.copyOf(usedKeys), sidebar));
            if (introConfig.isPresent()) {
                beginIntro(player, world, arena.playerSpawn().location(world), mock.savedBossStateJson, introConfig.get());
            } else {
                boss.start(plugin, player, mock.savedBossStateJson);
                player.sendMessage(TaText.line("<#7ce8ff>【模拟战】出战开始，单次出战限时四分钟（不计入成绩与奖励）。"));
            }
        } catch (RuntimeException exception) {
            mock.battling = false;
            clearIntro(player);
            if (sidebar != null) sidebar.remove();
            battles.remove(player.getUniqueId());
            if (boss != null) boss.remove();
            player.getInventory().setItem(8, null);
            player.setGameMode(original);
            player.setMaximumNoDamageTicks(originalMaximumNoDamageTicks);
            if (moved) returnToLobby(player);
            plugin.getLogger().log(Level.SEVERE, "总力战模拟战入场失败"
                    + battleLogContext(player, null, attemptId), exception);
            player.sendMessage(TaText.line("<#ffb4a8>无法进入模拟战，请稍后重试。"));
        }
    }

    /** 保存、回退、通关或放弃，数据库/会话更新后再清理现场。 */
    private void finish(Player player, String action, boolean move) {
        Battle battle = battles.get(player.getUniqueId());
        if (battle == null) return;
        Instant now = Instant.now();
        if (!now.isBefore(battle.battleActivity().start().plusSeconds(ACTIVITY_DURATION_SECONDS))
                || now.toEpochMilli() >= battle.expiresAt()) {
            endExpired(player, battle, now);
            return;
        }
        // 超过四分钟才击败 Boss 时，按超时保存剩余进度处理。
        if (action.equals("通关") && battle.startNanos() != 0
                && System.nanoTime() - battle.startNanos() >= 240_000_000_000L) action = "保存";
        if (battle.startNanos() == 0 && (action.equals("保存") || action.equals("通关"))) {
            logRollback(player, Level.INFO, "入场演出尚未结束，无法保存出战进度", null);
            action = "回退";
        }
        long millis = battle.startNanos() == 0 ? 0 : Math.min(ATTEMPT_DURATION_MILLIS, Math.max(0, (System.nanoTime() - battle.startNanos()) / 1_000_000L));

        MockSession mock = battle.mockSession();
        if (mock != null) {
            finishMock(player, battle, mock, action, millis, move);
            return;
        }

        try {
            switch (action) {
                case "保存" -> {
                    double health = Math.max(0.01, battle.boss().health());
                    Datamanager.saveAttempt(battle.challenge().id(), battle.attemptId(), millis, health,
                            battle.boss().saveStateJson(), Instant.now());
                }
                case "回退" -> Datamanager.rollbackAttempt(battle.challenge().id(), Instant.now());
                case "通关" -> Datamanager.completeChallenge(battle.challenge().id(), battle.attemptId(), millis, Instant.now());
                case "放弃" -> Datamanager.failChallenge(battle.challenge().id(), "GIVE_UP", Instant.now());
                default -> throw new IllegalArgumentException("未知出战操作");
            }
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "更新总力战出战状态失败，操作=" + action
                    + battleLogContext(player, battle.challenge().id(), battle.attemptId()), exception);
            player.sendMessage(TaText.line("<#b8ffde>挑战状态保存失败，请联系管理员。"));
            return;
        }
        // 必须等通关记录提交成功后再通报和发奖，避免失败或回退的出战被误报。
        if (action.equals("通关")) {
            broadcastCompletion(player, battle, millis);
            if (rewardService != null) {
                rewardService.grantClearRewards(player, battle.challenge().id(), battle.difficulty());
            }
        }
        battles.remove(player.getUniqueId());
        battle.sidebar().remove();
        clearIntro(player);
        battle.boss().remove();
        cleanInventory(player, battle.identities());
        clearEffects(player);
        player.setGameMode(battle.originalMode());
        player.setMaximumNoDamageTicks(battle.originalMaximumNoDamageTicks());
        if (move && !player.isDead()) {
            returnToLobby(player);
        }
        player.sendMessage(TaText.line("<#b8ffde>本次出战：" + TaText.escape(action)));
    }

    private void finishMock(Player player, Battle battle, MockSession mock, String action, long millis, boolean move) {
        switch (action) {
            case "保存" -> {
                mock.savedBossHealth = Math.max(0.01, battle.boss().health());
                mock.savedBattleMillis += millis;
                mock.savedBossStateJson = battle.boss().saveStateJson();
                mock.savedAttemptIds.add(battle.attemptId());
                mock.usedIdentities.addAll(battle.mockUsedKeys());
                mock.battling = false;
            }
            case "回退" -> mock.battling = false;
            case "通关", "放弃" -> mock.battling = false;
            default -> throw new IllegalArgumentException("未知模拟战操作");
        }
        if (action.equals("通关")) {
            long totalMillis = battle.savedBattleMillis() + millis;
            difficulties.fromId(battle.difficulty()).ifPresent(diff -> {
                String bossName = bosses.find(battle.battleActivity().bossId()).map(AssaultBoss::displayName)
                        .orElse(battle.battleActivity().bossId());
                String time = String.format(java.util.Locale.ROOT, "%d:%02d.%03d",
                        totalMillis / 60_000, totalMillis / 1000 % 60, totalMillis % 1000);
                player.sendMessage(TaText.line("<b><#7ce8ff>[模拟战通关] <#b8ffde>"
                        + TaText.escape(bossName) + " <#aab8b0>（"
                        + TaText.escape(battle.difficulty().toUpperCase(java.util.Locale.ROOT)) + "）"
                        + " <#b8ffde>用时 <#ffd166>" + time + " <#b8ffde>模拟得分 <#ffd166>" + diff.score(totalMillis)
                        + " <#aab8b0>（不计入榜单与奖励）"));
            });
        }
        battles.remove(player.getUniqueId());
        battle.sidebar().remove();
        clearIntro(player);
        battle.boss().remove();
        cleanInventory(player, battle.identities());
        clearEffects(player);
        player.setGameMode(battle.originalMode());
        player.setMaximumNoDamageTicks(battle.originalMaximumNoDamageTicks());
        if (move && !player.isDead()) {
            returnToLobby(player);
        }
        if (action.equals("通关") || action.equals("放弃")) {
            mockSessions.remove(player.getUniqueId());
            deleteMockWorld(mock.worldName);
        }
        player.sendMessage(TaText.line("<#7ce8ff>【模拟战】本次出战：" + TaText.escape(action)));
    }

    /** 通报本次挑战的累计战斗时间与四分钟 Boss 计分结果。 */
    private void broadcastCompletion(Player player, Battle battle, long finalBattleMillis) {
        long totalMillis = battle.savedBattleMillis() + finalBattleMillis;
        difficulties difficulty = difficulties.fromId(battle.difficulty()).orElse(null);
        if (difficulty == null) {
            plugin.getLogger().warning("无法通报总力战成绩，未知难度：" + battle.difficulty());
            return;
        }
        String bossName = bosses.find(battle.battleActivity().bossId()).map(AssaultBoss::displayName)
                .orElse(battle.battleActivity().bossId());
        String time = String.format(java.util.Locale.ROOT, "%d:%02d.%03d",
                totalMillis / 60_000, totalMillis / 1000 % 60, totalMillis % 1000);
        Bukkit.broadcast(TaText.line("<b><#ffd166>[总力战] <#b8ffde>"
                + TaText.escape(player.getName()) + " 击败了 " + TaText.escape(bossName)
                + " <#aab8b0>（" + TaText.escape(battle.difficulty().toUpperCase(java.util.Locale.ROOT)) + "）"
                + " <#b8ffde>用时 <#ffd166>" + time + " <#b8ffde>得分 <#ffd166>" + difficulty.score(totalMillis)));
    }

    /** 创建仅用于镜头的展示实体，玩家以旁观视角跟随它。 */
    private void beginIntro(Player player, World world, Location playerSpawn, String savedStateJson, AssaultBoss.IntroConfig config) {
        List<AssaultBoss.CameraPoint> points = config.points();
        for (int i = 0; i < points.size() - 1; i++) {
            if (points.get(i).durationTicks() <= 0) throw new IllegalArgumentException("入场镜头每段移动时间必须大于零");
        }
        AssaultBoss.CameraPoint first = points.getFirst();
        Location initial = new Location(world, first.x(), first.y(), first.z(), first.yaw(), first.pitch());
        ItemDisplay camera = world.spawn(initial, ItemDisplay.class, display -> {
            display.setPersistent(false);
            display.setTeleportDuration(1);
        });
        Intro intro = new Intro(camera, playerSpawn, savedStateJson, config);
        intros.put(player.getUniqueId(), intro);
        Battle battle = battles.get(player.getUniqueId());
        Entity bossEntity = Bukkit.getEntity(battle.boss().entityId());
        if (bossEntity instanceof LivingEntity living) living.setInvulnerable(true);
        internalCameraChanges.add(player.getUniqueId());
        internalTeleports.add(player.getUniqueId());
        try {
            player.setGameMode(GameMode.SPECTATOR);
            // 先把玩家送到镜头起点，确保客户端能接收新生成的展示实体。
            if (!player.teleport(initial)) throw new IllegalStateException("无法传送到入场镜头起点");
        } finally {
            internalTeleports.remove(player.getUniqueId());
            internalCameraChanges.remove(player.getUniqueId());
        }
        player.sendMessage(TaText.line("<#b8ffde>入场演出中，按 Shift 跳过。"));
        updateIntroTitle(player, intro);
        // 在任务中等待玩家实际开始跟踪镜头实体，再绑定旁观目标。
        intro.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> advanceIntro(player, intro), 1L, 1L);
    }

    /** 记录回退触发原因及关联出战，并保留异常堆栈供排查。 */
    private void logRollback(Player player, Level level, String reason, Throwable exception) {
        Battle battle = battles.get(player.getUniqueId());
        if (battle == null) return;
        String challengeId = battle.challenge() == null ? null : battle.challenge().id();
        plugin.getLogger().log(level, "总力战触发出战回退，原因=" + reason
                + battleLogContext(player, challengeId, battle.attemptId()), exception);
    }

    private static String battleLogContext(Player player, String challengeId, String attemptId) {
        return "，玩家=" + player.getName()
                + "，世界=" + player.getWorld().getName()
                + "，挑战=" + (challengeId == null ? "无" : challengeId)
                + "，出战=" + attemptId;
    }

    /** 使用平滑插值沿配置点位移动，并对朝向使用最短旋转路径。 */
    private void advanceIntro(Player player, Intro intro) {
        if (intros.get(player.getUniqueId()) != intro) return;
        if (!player.isOnline()) {
            logRollback(player, Level.INFO, "玩家在入场演出期间离线", null);
            finish(player, "回退", false);
            return;
        }
        if (!intro.camera.isValid()) {
            logRollback(player, Level.WARNING, "入场镜头实体失效", null);
            finish(player, "回退", true);
            return;
        }
        try {
            if (!intro.attached) {
                if (!intro.camera.isTrackedBy(player)) {
                    if (++intro.trackingWaitTicks > 100) throw new IllegalStateException("玩家未能加载入场镜头实体");
                    return;
                }
                internalCameraChanges.add(player.getUniqueId());
                internalTeleports.add(player.getUniqueId());
                try { player.setSpectatorTarget(intro.camera); }
                finally {
                    internalTeleports.remove(player.getUniqueId());
                    internalCameraChanges.remove(player.getUniqueId());
                }
                if (!intro.camera.equals(player.getSpectatorTarget())) throw new IllegalStateException("无法绑定入场镜头目标");
                intro.attached = true;
                return;
            }
            intro.titleTicks++;
            int charTicks = Math.max(1, intro.config.titleCharacterTicks());
            if (intro.titleTicks % charTicks == 0) updateIntroTitle(player, intro);
            AssaultBoss.CameraPoint from = intro.config.points().get(intro.segment);
            AssaultBoss.CameraPoint to = intro.config.points().get(intro.segment + 1);
            if (intro.tick == intro.nextCameraUpdate) {
                // 展示实体的传送插值最多支持 59 刻；长镜头分段交由客户端平滑移动。
                int duration = Math.min(40, from.durationTicks() - intro.tick);
                double t = (double) (intro.tick + duration) / from.durationTicks();
                double smooth = t * t * (3 - 2 * t);
                float yawDelta = (float) ((((to.yaw() - from.yaw()) % 360) + 540) % 360 - 180);
                Location next = new Location(intro.camera.getWorld(),
                        from.x() + (to.x() - from.x()) * smooth,
                        from.y() + (to.y() - from.y()) * smooth,
                        from.z() + (to.z() - from.z()) * smooth,
                        (float) (from.yaw() + yawDelta * smooth),
                        (float) (from.pitch() + (to.pitch() - from.pitch()) * smooth));
                intro.camera.setTeleportDuration(duration);
                if (!intro.camera.teleport(next)) throw new IllegalStateException("镜头实体移动失败");
                intro.nextCameraUpdate = intro.tick + duration;
            }
            intro.tick++;
            if (intro.tick >= from.durationTicks()) {
                intro.segment++;
                intro.tick = 0;
                intro.nextCameraUpdate = 0;
                if (intro.segment >= intro.config.points().size() - 1) completeIntro(player, intro);
            }
        } catch (RuntimeException exception) {
            logRollback(player, Level.WARNING, "入场演出失败：" + exception.getMessage(), exception);
            finish(player, "回退", true);
        }
    }

    /** 按 Unicode 字符逐字显示主标题，完成后显示副标题。 */
    private void updateIntroTitle(Player player, Intro intro) {
        String text = intro.config.title();
        int charTicks = Math.max(1, intro.config.titleCharacterTicks());
        int total = text.codePointCount(0, text.length());
        int count = Math.min(total, 1 + intro.titleTicks / charTicks);
        String visible = text.substring(0, text.offsetByCodePoints(0, count));
        Component subtitle = count >= total ? TaText.line(intro.config.subtitle()) : Component.empty();
        player.showTitle(Title.title(TaText.line("<bold><#d5b5ff>" + TaText.escape(visible)), subtitle,
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(1), Duration.ZERO)));
    }

    /** 演出结束或跳过后恢复玩家视角，再开启 Boss 技能和出战计时。 */
    private void completeIntro(Player player, Intro intro) {
        UUID id = player.getUniqueId();
        if (intros.get(id) != intro) return;
        Battle battle = battles.get(id);
        if (battle == null) { clearIntro(player); return; }
        Instant now = Instant.now();
        if (!now.isBefore(battle.battleActivity().start().plusSeconds(ACTIVITY_DURATION_SECONDS))
                || now.toEpochMilli() >= battle.expiresAt()) {
            endExpired(player, battle, now);
            return;
        }
        clearIntro(player);
        try {
            player.setGameMode(GameMode.ADVENTURE);
            if (!teleport(player, intro.playerSpawn)) throw new IllegalStateException("入场演出结束后传送失败");
            Entity bossEntity = Bukkit.getEntity(battle.boss().entityId());
            if (!(bossEntity instanceof LivingEntity living) || !living.isValid()) throw new IllegalStateException("入场演出结束时 Boss 不存在");
            // 先解除入场镜头施加的无敌，再交由 Boss 控制器按自身激活延迟管理无敌状态。
            living.setInvulnerable(false);
            battle.boss().start(plugin, player, intro.savedStateJson);
            battles.put(id, new Battle(battle.challenge(), battle.mockSession(), battle.battleActivity(),
                    battle.difficulty(), battle.expiresAt(), battle.savedBattleMillis(), battle.attemptId(),
                    battle.boss(), System.nanoTime(), battle.originalMode(), battle.originalMaximumNoDamageTicks(),
                    battle.identities(), battle.mockUsedKeys(), battle.sidebar()));
            // 无论镜头自然结束还是玩家跳过，都在战斗真正开始时显示同一句台词。
            if (intro.config.dialogue() != null && !intro.config.dialogue().isBlank()) {
                player.sendActionBar(TaText.line(intro.config.dialogue()));
            }
            player.sendMessage(TaText.line(battle.mockSession() != null
                    ? "<#7ce8ff>【模拟战】出战开始，单次出战限时四分钟（不计入成绩与奖励）。"
                    : "<#b8ffde>出战开始，单次出战限时四分钟。"));
        } catch (RuntimeException exception) {
            logRollback(player, Level.WARNING, "入场演出结束后无法开始战斗：" + exception.getMessage(), exception);
            finish(player, "回退", true);
        }
    }

    /** 清除镜头任务、旁观目标和展示实体；调用方负责恢复游戏模式和传送。 */
    private void clearIntro(Player player) {
        Intro intro = intros.remove(player.getUniqueId());
        if (intro == null) return;
        if (intro.task != null) intro.task.cancel();
        if (player.isOnline()) player.clearTitle();
        internalCameraChanges.add(player.getUniqueId());
        internalTeleports.add(player.getUniqueId());
        try {
            if (player.isOnline() && player.getGameMode() == GameMode.SPECTATOR && intro.camera.equals(player.getSpectatorTarget())) {
                player.setSpectatorTarget(null);
            }
        } finally {
            internalTeleports.remove(player.getUniqueId());
            internalCameraChanges.remove(player.getUniqueId());
            intro.camera.remove();
        }
    }

    private void skipIntro(Player player) {
        Intro intro = intros.get(player.getUniqueId());
        if (intro != null) Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && intros.get(player.getUniqueId()) == intro) completeIntro(player, intro);
        });
    }

    public void exit(Player player) { finish(player, "保存", true); }
    public void reset(Player player) { finish(player, "回退", true); }

    public void giveUp(Player player) {
        if (battles.containsKey(player.getUniqueId())) { finish(player, "放弃", true); return; }
        MockSession mock = mockSessions.remove(player.getUniqueId());
        if (mock != null) {
            if (player.getWorld().getName().equals(mock.worldName)) {
                returnToLobby(player);
            }
            deleteMockWorld(mock.worldName);
            player.sendMessage(TaText.line("<#7ce8ff>【模拟战】已结束模拟战。"));
            return;
        }
        try {
            var challenge = Datamanager.findActiveChallenge(player.getUniqueId());
            if (challenge.isEmpty()) { player.sendMessage(TaText.line("<#b8ffde>当前没有挑战。")); return; }
            Datamanager.failChallenge(challenge.get().id(), "GIVE_UP", Instant.now());
            returnToLobby(player);
            player.sendMessage(TaText.line("<#b8ffde>已放弃挑战。"));
        } catch (SQLException exception) { plugin.getLogger().log(Level.SEVERE, "放弃挑战失败", exception); player.sendMessage(TaText.line("<#b8ffde>放弃挑战失败。")); }
    }

    /** 每秒检查战斗限时、更新侧边栏倒计时并清理过期挑战/模拟战。 */
    public void tick() {
        Instant now = Instant.now();
        long nowMs = now.toEpochMilli();
        for (UUID id : Set.copyOf(battles.keySet())) {
            Battle battle = battles.get(id);
            Player player = Bukkit.getPlayer(id);
            if (battle == null || player == null) continue;
            if (!now.isBefore(battle.battleActivity().start().plusSeconds(ACTIVITY_DURATION_SECONDS))
                    || nowMs >= battle.expiresAt()) {
                endExpired(player, battle, now);
                continue;
            }
            boolean inIntro = battle.startNanos() == 0;
            long attemptElapsedMs = inIntro ? 0L : Math.max(0L, (System.nanoTime() - battle.startNanos()) / 1_000_000L);
            if (!inIntro && attemptElapsedMs >= ATTEMPT_DURATION_MILLIS) {
                finish(player, "保存", true);
                continue;
            }
            long attemptRemainingMs = inIntro ? ATTEMPT_DURATION_MILLIS : Math.max(0L, ATTEMPT_DURATION_MILLIS - attemptElapsedMs);
            long challengeRemainingMs = Math.max(0L, battle.expiresAt() - nowMs);
            long totalBattleMs = battle.savedBattleMillis() + attemptElapsedMs;
            battle.sidebar().update(attemptRemainingMs, challengeRemainingMs, totalBattleMs, inIntro);
        }
        for (UUID id : Set.copyOf(mockSessions.keySet())) {
            if (battles.containsKey(id)) continue;
            MockSession mock = mockSessions.get(id);
            if (mock == null) continue;
            if (nowMs >= mock.expiresAt || !now.isBefore(mock.activity.start().plusSeconds(ACTIVITY_DURATION_SECONDS))) {
                expireMockSession(id, mock);
            }
        }
    }

    private void expireMockSession(UUID playerId, MockSession mock) {
        mockSessions.remove(playerId);
        Player player = Bukkit.getPlayer(playerId);
        if (player != null && player.isOnline() && player.getWorld().getName().equals(mock.worldName)) {
            returnToLobby(player);
        }
        deleteMockWorld(mock.worldName);
        if (player != null && player.isOnline()) {
            player.sendMessage(TaText.line("<#7ce8ff>【模拟战】已到期结束。"));
        }
    }

    private void deleteMockWorld(String worldName) {
        try {
            Worldmanager.deleteWorld(worldName);
        } catch (IOException | RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "删除模拟战临时世界失败：" + worldName, exception);
        }
    }

    private void endExpired(Player player, Battle battle, Instant now) {
        try {
            if (battle.mockSession() == null) {
                String reason = !now.isBefore(battle.battleActivity().start().plusSeconds(ACTIVITY_DURATION_SECONDS))
                        ? "ACTIVITY_ENDED" : "EXPIRED";
                Datamanager.failChallenge(battle.challenge().id(), reason, now);
            }
            battles.remove(player.getUniqueId());
            battle.sidebar().remove();
            clearIntro(player);
            battle.boss().remove();
            cleanInventory(player, battle.identities());
            clearEffects(player);
            player.setGameMode(battle.originalMode());
            player.setMaximumNoDamageTicks(battle.originalMaximumNoDamageTicks());
            if (!player.isDead()) returnToLobby(player);
            if (battle.mockSession() != null) {
                mockSessions.remove(player.getUniqueId());
                deleteMockWorld(battle.mockSession().worldName);
            }
            player.sendMessage(TaText.line(battle.mockSession() != null ? "<#7ce8ff>【模拟战】已结束。" : "<#b8ffde>挑战已结束。"));
        } catch (SQLException | RuntimeException exception) { plugin.getLogger().log(Level.SEVERE, "结束过期挑战失败", exception); }
    }

    /** 出入战斗时移除药水效果，避免大厅与战斗互相携带状态。 */
    private void clearEffects(Player player) {
        for (var effect : List.copyOf(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        player.setFreezeTicks(0);
    }

    /** 逐格移除非入场物品，保留入场物品当前的数量和状态。 */
    private void cleanInventory(Player player, Set<String> original) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getType().isAir()) continue;
            if (isControl(item) || !original.contains(EquipmentCheck.identity(item))) inventory.setItem(slot, null);
        }
        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir() && (isControl(cursor) || !original.contains(EquipmentCheck.identity(cursor)))) player.setItemOnCursor(null);
    }

    private ItemStack controlItem() {
        ItemStack item = new ItemStack(Material.CLOCK);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(TaText.line("<#ffd166>总力战操作"));
        meta.getPersistentDataContainer().set(controlKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }
    private boolean isControl(ItemStack item) { return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(controlKey, PersistentDataType.BYTE); }
    private boolean teleport(Player player, org.bukkit.Location location) {
        internalTeleports.add(player.getUniqueId());
        try { return player.teleport(location); } finally { internalTeleports.remove(player.getUniqueId()); }
    }

    /** 大厅不可用或传送被拒绝时，尝试使用普通世界的出生点脱离场地。 */
    private void returnToLobby(Player player) {
        try {
            if (teleport(player, Filereader.ArenaConfig.lobbySpawn())
                    && !player.getWorld().getName().startsWith("ta_")) return;
            plugin.getLogger().warning("玩家未能传送到总力战大厅：" + player.getName());
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "玩家返回总力战大厅失败：" + player.getName(), exception);
        }
        if (player.getWorld().getName().startsWith("ta_")) {
            World fallback = Bukkit.getWorlds().stream()
                    .filter(world -> !world.getName().startsWith("ta_"))
                    .findFirst().orElse(null);
            try {
                if (fallback != null && teleport(player, fallback.getSpawnLocation())
                        && !player.getWorld().getName().startsWith("ta_")) {
                    player.sendMessage(TaText.line("<#ffd166>大厅暂不可用，已将你送到普通世界出生点。"));
                    return;
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "玩家脱离总力战场地失败：" + player.getName(), exception);
            }
        }
        player.sendMessage(TaText.line("<#ffb4a8>返回大厅失败，请联系管理员。"));
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) { if (battles.containsKey(event.getPlayer().getUniqueId())) event.setCancelled(true); }

    /** 旁观视角按 Shift 时可能先触发退出旁观事件，也兼容普通潜行事件。 */
    @EventHandler(ignoreCancelled = true)
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        Player player = event.getPlayer();
        Intro intro = intros.get(player.getUniqueId());
        if (intro != null && !internalCameraChanges.contains(player.getUniqueId()) && event.getSpectatorTarget().equals(intro.camera)) {
            skipIntro(player);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        if (event.isSneaking() && intros.containsKey(event.getPlayer().getUniqueId())) skipIntro(event.getPlayer());
    }

    /** 受伤事件结束后的下一刻再次清零，覆盖其他逻辑在本次受伤中写入的无敌时间。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Battle battle = battles.get(player.getUniqueId());
        if (battle == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            // 玩家可能已经结束出战或开始了新一轮，不要修改其他状态下的无敌时间。
            if (battles.get(player.getUniqueId()) == battle && player.isOnline()) player.setNoDamageTicks(0);
        });
    }
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() == EquipmentSlot.HAND
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)
                && battles.containsKey(event.getPlayer().getUniqueId()) && isControl(event.getItem())) {
            event.setCancelled(true);
            tamenu.open(event.getPlayer());
        }
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (intros.containsKey(id) && event.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE) return;
        boolean sameWorld = event.getTo() != null && event.getFrom().getWorld().equals(event.getTo().getWorld());
        // 拒绝未经总力战管理器安排的跨世界入场，避免其他传送方式绕过单人限制。
        if (!internalTeleports.contains(id) && event.getTo() != null
                && event.getTo().getWorld().getName().startsWith("ta_") && !sameWorld) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(TaText.line("<#ffb4a8>不能通过传送进入总力战场地。"));
            return;
        }
        if (internalTeleports.contains(id) || !battles.containsKey(id)) return;
        // 同世界内使用末影珍珠、紫颂果等正常位移道具直接放行，不触发回退。
        if (sameWorld && isAllowedArenaTeleport(event.getCause())) return;
        Player player = event.getPlayer();
        String destination = event.getTo() == null ? "无" : event.getTo().getWorld().getName();
        logRollback(player, Level.WARNING,
                "出战中触发外部传送，原因类型=" + event.getCause() + "，目标世界=" + destination, null);
        finish(player, "回退", false);
        if (battles.containsKey(id)) return;
        // 等原传送处理完再检查实际位置，成功离开场地时保留原目的地。
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && !player.isDead() && !battles.containsKey(id)
                    && player.getWorld().getName().startsWith("ta_")) {
                returnToLobby(player);
            }
        });
    }

    static boolean isAllowedArenaTeleport(PlayerTeleportEvent.TeleportCause cause) {
        return cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT
                || cause == PlayerTeleportEvent.TeleportCause.DISMOUNT
                || cause == PlayerTeleportEvent.TeleportCause.EXIT_BED;
    }
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!battles.containsKey(id)) return;
        logRollback(event.getPlayer(), Level.INFO, "玩家在出战期间离线", null);
        finish(event.getPlayer(), "回退", false);
        if (!battles.containsKey(id)) returnToLobby.add(id);
    }
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        boolean pendingReturn = returnToLobby.remove(id);
        boolean inArena = player.getWorld().getName().startsWith("ta_");
        boolean hadControlItem = !battles.containsKey(id) && removeResidualControlItems(player);
        if (!pendingReturn && !inArena && !hadControlItem) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                if (pendingReturn || inArena || hadControlItem) returnToLobby.add(id);
                return;
            }
            if (battles.containsKey(id)) return;
            if ((inArena || hadControlItem)
                    && (player.getGameMode() == GameMode.ADVENTURE || player.getGameMode() == GameMode.SPECTATOR)) {
                player.setGameMode(GameMode.SURVIVAL);
            }
            if (player.getWorld().getName().startsWith("ta_") || hadControlItem) returnToLobby(player);
        });
    }

    /** 清理异常崩溃后残留在玩家背包或光标上的总力战操作时钟。 */
    private boolean removeResidualControlItems(Player player) {
        boolean removed = false;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (isControl(item)) {
                inventory.setItem(slot, null);
                removed = true;
            }
        }
        ItemStack cursor = player.getItemOnCursor();
        if (isControl(cursor)) {
            player.setItemOnCursor(null);
            removed = true;
        }
        return removed;
    }
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (!battles.containsKey(event.getEntity().getUniqueId())) return;
        event.setKeepInventory(true);
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        event.getDrops().clear();
        finish(event.getEntity(), "保存", false);
    }
    /** 总力战期间关闭原版弓/弩满蓄力箭矢暴击，统一由总力战战斗属性系统结算暴击。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof AbstractArrow arrow
                && arrow.getShooter() instanceof Player shooter
                && battles.containsKey(shooter.getUniqueId())) {
            arrow.setCritical(false);
        }
    }

    /** 总力战期间按防具「受治疗强化」词条提升玩家的生命回复量。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerHeal(EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player player) || !battles.containsKey(player.getUniqueId())) return;
        if (event.getAmount() <= 0) return;
        double bonus = equipmentAttributes.readDefenseAttributes(player).healingBonus();
        if (bonus > 0) {
            event.setAmount(event.getAmount() * (1.0 + bonus));
        }
    }

    /** 为本场玩家（含远程投射物）与 Boss 的攻击计算总力战倍率。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombatDamage(EntityDamageByEntityEvent event) {
        Player attacker = attackingPlayer(event.getDamager());
        if (attacker != null) {
            Battle battle = battles.get(attacker.getUniqueId());
            if (battle == null || !battle.boss().isCombatTarget(event.getEntity().getUniqueId())) return;
            AssaultBoss definition = bosses.find(battle.battleActivity().bossId()).orElse(null);
            if (definition == null || event.getDamage() <= 0) return;
            // 抵消原版近战跳劈 1.5x 暴击倍率，仅保留总力战洗练与饰品暴击结算。
            double baseDamage = event.getDamager() instanceof Player && event.isCritical()
                    ? event.getDamage() / 1.5
                    : event.getDamage();
            var attackerAttrs = accessoryEffects.applyOffHand(equipmentAttributes.read(event.getDamager()),
                    attacker.getInventory().getItemInOffHand());
            var defenderAttrs = definition.combatAttributes(battle.difficulty());
            var result = DamageCalculator.playerAttack(baseDamage, attackerAttrs, defenderAttrs);
            if (result.dodged()) {
                event.setDamage(0.0);
                attacker.sendActionBar(TaText.line("<#aab8b0>Boss 闪避了你的攻击！"));
            } else {
                event.setDamage(result.damage());
                if (result.critical()) {
                    criticalHits.put(event, 1.0 + attackerAttrs.stunEfficiency());
                }
            }
            DamageIndicatorService indicator = Task.damageIndicator();
            if (indicator != null) {
                indicator.recordCombatHit(event, attackerAttrs.type(), defenderAttrs.type(), result.critical());
            }
        } else if (event.getEntity() instanceof Player player) {
            Battle battle = battles.get(player.getUniqueId());
            if (battle != null && battle.boss().entityId().equals(event.getDamager().getUniqueId()) && event.getDamage() > 0) {
                AssaultBoss definition = bosses.find(battle.battleActivity().bossId()).orElse(null);
                CombatAttributes.BossAttack bossAttack = definition == null
                        ? CombatAttributes.BossAttack.DEFAULT
                        : definition.bossAttack(battle.difficulty());
                CombatAttributes.Defender playerDefense = equipmentAttributes.readDefenseAttributes(player);
                var result = DamageCalculator.bossAttack(event.getDamage(), bossAttack, playerDefense);
                if (result.dodged()) {
                    event.setCancelled(true);
                    player.sendActionBar(TaText.line("<#b8ffde>✦ 闪避了 Boss 的攻击！"));
                    return;
                }
                if (result.damage() <= 0.0) {
                    event.setCancelled(true);
                    return;
                }
                event.setDamage(result.damage());
                DamageIndicatorService indicator = Task.damageIndicator();
                if (indicator != null) {
                    indicator.recordCombatHit(event, bossAttack.type(), playerDefense.type(), result.critical());
                }
            }
        }
    }

    /** 仅在伤害最终有效且触发战斗系统暴击时累计眩晕。 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onCritical(EntityDamageByEntityEvent event) {
        Double stunMultiplier = criticalHits.remove(event);
        Player player = attackingPlayer(event.getDamager());
        if (event.isCancelled() || stunMultiplier == null || player == null || event.getFinalDamage() <= 0) return;
        Battle battle = battles.get(player.getUniqueId());
        if (battle != null && battle.boss().entityId().equals(event.getEntity().getUniqueId())) {
            battle.boss().onCritical(stunMultiplier);
        }
    }

    static Player attackingPlayer(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    @EventHandler
    public void onBossDeath(EntityDeathEvent event) {
        for (Map.Entry<UUID, Battle> entry : Map.copyOf(battles).entrySet()) {
            if (!entry.getValue().boss().entityId().equals(event.getEntity().getUniqueId())) continue;
            event.getDrops().clear();
            event.setDroppedExp(0);
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) finish(player, "通关", true);
            return;
        }
    }
    public void shutdown() {
        for (UUID id : Set.copyOf(battles.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) finish(player, "回退", false);
        }
        for (UUID id : Set.copyOf(mockSessions.keySet())) {
            MockSession mock = mockSessions.remove(id);
            if (mock != null) deleteMockWorld(mock.worldName);
        }
    }
}
