package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.data.AiMemoryRepository;
import com.mlc.mlcbot.data.AiConfigRepository;
import com.mlc.mlcbot.data.AiProfileConfig;
import com.mlc.mlcbot.BotIdentity;
import org.bukkit.Material;

import com.google.gson.*;
import com.mlc.mlcbot.navigation.BotNavigator;
import com.mlc.mlcbot.management.ai.AiGoalManager.Kind;
import com.mlc.mlcbot.management.ai.AiGoalManager.Job;
import com.mlc.mlcbot.aiplayer.api.AiPlayerModule;
import com.mlc.mlcbot.management.ai.AiLlmClient.InvalidLlmResponseException;
import com.mlc.mlcbot.management.ai.AiLlmClient.LlmHttpException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Item;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.entity.Projectile;
import org.bukkit.Location;
import org.bukkit.event.*;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import com.mlc.mlcbot.management.DemandTicker;

/** Conversational AI attached to managed bot entities. All entity access stays on the server thread. */
public final class AiPlayers implements Listener, AiPlayerModule, AiCommands {
    private final JavaPlugin plugin;
    private final AiBotEntities manager;
    private final AiConfigRepository configStore;
    private YamlConfiguration config;
    private volatile Map<String, AiProfileConfig> profiles = Map.of();
    private long reloadVersion;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final ThreadPoolExecutor memoryWorker;
    private final AiMemoryRepository longTerm;
    private final AiPersistence persistence;
    private final AiPermissionUsers permissionUsers;
    private boolean restoring;
    private final AtomicLong memoryRejected = new AtomicLong();
    private final AtomicLong memoryFailures = new AtomicLong();
    private final AtomicLong modelFailures = new AtomicLong();
    private final AtomicInteger activeDecisions = new AtomicInteger();
    private final DemandTicker ticker;
    private BukkitTask restoreRetry;
    private long tick;
    private final AiLlmClient llm = new AiLlmClient();
    private final Map<UUID, State> bots = new ConcurrentHashMap<>();
    // The runtime identity changes on respawn, so the cooldown follows the stable AI identity.
    private final Map<String, Long> defeatCooldowns = new HashMap<>();
    private final ArrayDeque<Long> globalRequests = new ArrayDeque<>();
    private long globalDegradedUntil;
    private int globalFailures;
    private boolean healthProbeInFlight;
    private volatile boolean closed;
    private final AiRestoreQueue restores = new AiRestoreQueue();
    private record ConfigReload(YamlConfiguration config, Map<String, AiProfileConfig> profiles, Exception failure) { }
    private record SocialEvent(UUID eventId, UUID sender, String name, boolean admin, String text) {
        SocialEvent(UUID sender, String name, boolean admin, String text) { this(UUID.randomUUID(), sender, name, admin, text); }
        String payload() { return "event_id=" + eventId + " role=" + (admin ? "ADMIN" : "PLAYER") + " " + text; }
    }
    private record PendingChat(long chatGeneration, UUID speaker, String speakerName, String impression, int affinityDelta, boolean firstPart, long createdAt) { }
    private static final class State {
        boolean dying;
        long sleepStarted;
        final UUID id;
        final String name;
        final String memoryKey;
        final AiBody body;
        long nextIdle, lastPriority, lastDanger, nextEat, nextScan;
        UUID pendingSpeaker;
        String pendingSpeakerName;
        boolean pendingSpeakerAdmin;
        final Map<UUID, Long> lastInteractionMemory = new LinkedHashMap<>();
        final Map<UUID, Long> gestureCooldown = new LinkedHashMap<>();
        final Map<UUID, Integer> affinity = new HashMap<>();
        boolean affinityLoaded;
        AiAffinityCombat affinityCombat;
        final Map<UUID, Long> recentAttackers = new LinkedHashMap<>();
        final Map<UUID, Long> aiChatCooldown = new LinkedHashMap<>();
        final Map<String, Long> unavailableResources = new LinkedHashMap<>();
        AiPerception.Snapshot snapshot;
        AiGoalManager goals;
        Goal goal;
        CraftGoal craftGoal;
        GatherGoal gatherGoal;
        String lastBlocker;
        String memorySummary = "";
        int eventsSinceCompact;
        int consecutiveAiTurns;
        int actionNudgeCount;
        int autoFollowUpCount;
        String lastHumanText = "";
        boolean executingGoalStep;
        volatile boolean modeAutoEat = true;
        volatile boolean modeCollectDrops = true;
        volatile boolean modeSelfDefense = true;
        volatile boolean modeStay = false;
        List<AiMemoryRepository.Landmark> landmarks = List.of();
        final ArrayDeque<String> memory = new ArrayDeque<>();
        final ArrayDeque<Long> requests = new ArrayDeque<>();
        final List<String> pending = new ArrayList<>();
        final List<SocialEvent> pendingSocial = new ArrayList<>();
        List<SocialEvent> inFlightSocial = List.of();
        boolean socialRequeued;
        BukkitTask debounce, combatSummary;
        double accumulatedDamage;
        Boolean wasNight, wasStorm, inventoryFull;
        boolean lowHealth, falling;
        boolean sleeping;
        long lastHumanSeen;
        String lastAttacker;
        long firstMessage, generation, chatGeneration, degradedUntil, lastUnavailableNotice;
        boolean inFlight;
        boolean scriptAtDispatch;
        Future<?> requestTask;
        final ConcurrentLinkedDeque<PendingChat> outboundChats = new ConcurrentLinkedDeque<>();
        int failures, gatherRetries, actionErrorRetries;
        State(Player bot, AiBody body, String memoryKey) {
            this.id = bot.getUniqueId(); this.name = bot.getName(); this.body = body; this.memoryKey = memoryKey;
            this.nextIdle = 0;
            this.lastHumanSeen = System.currentTimeMillis();
        }
    }
    public AiPlayers(JavaPlugin plugin, AiBotEntities manager, AiMemoryRepository longTerm, AiConfigRepository configStore) {
        this.plugin = plugin;
        this.manager = manager;
        this.configStore = configStore;
        config = configStore.loadInitial();
        profiles = configStore.loadProfiles();
        this.longTerm = longTerm;
        var luckPermsPlugin = Bukkit.getPluginManager().getPlugin("LuckPerms");
        var luckPerms = luckPermsPlugin != null && luckPermsPlugin.isEnabled()
                ? Bukkit.getServicesManager().load(net.luckperms.api.LuckPerms.class) : null;
        this.permissionUsers = luckPerms == null ? null : new AiPermissionUsers(luckPerms, plugin.getLogger());
        memoryWorker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(256), runnable -> {
                    Thread thread = new Thread(runnable, "mlc-ai-memory");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy()) {
            @Override protected void terminated() {
                try { longTerm.close(); } catch (Exception error) { logMemory(error); }
            }
        };
        this.persistence = new AiPersistence(plugin, memoryWorker);
        manager.setAiRemovalListener(id -> {
            State state = bots.get(id);
            if (state != null) discard(state);
        });
        Bukkit.getPluginManager().registerEvents(this, plugin);
        ticker = new DemandTicker(plugin, this::tick);
        pruneExpiredEvents();
        scheduleRestore(1L);
    }
    @Override public Player spawn(Player near, String name) {
        requireMainThread();
        if (near == null) throw new IllegalArgumentException("请指定生成参考玩家或坐标。");
        return spawn(manager.findPracticeSpawn(near), name);
    }
    @Override public Player spawn(Location at, String name) {
        requireMainThread();
        if (at == null || at.getWorld() == null) throw new IllegalArgumentException("生成位置必须指定世界。");
        if (name == null || !name.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("名称须为 1–16 位英文字母、数字或下划线。");
        }
        for (State state : List.copyOf(bots.values())) {
            if (manager.aiHandle(state.id) == null || !manager.aiHandle(state.id).getBukkitEntity().isValid()) discard(state);
        }
        if (!config.getBoolean("module.enabled", true)) throw new IllegalArgumentException("AI 玩家模块已禁用。");
        if (!restoring && bots.size() >= Math.max(1, config.getInt("module.max-concurrent-ai-players", 5))) throw new IllegalArgumentException("AI 玩家数量已达上限。");
        String memoryKey = "ai:" + UUID.nameUUIDFromBytes(("mlc-ai:" + name.toLowerCase(Locale.ROOT))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (!restoring && persistence.contains(name)) throw new IllegalArgumentException("已有同名的持久 AI 玩家。");
        if (bots.values().stream().anyMatch(state -> state.memoryKey.equals(memoryKey))) {
            throw new IllegalArgumentException("已有同名的运行中 AI 玩家。");
        }
        Player bot = manager.spawnAi(at, name);
        State state = new State(bot, new AiBody(new EmbeddedAiPlayer(manager.aiHandle(bot.getUniqueId())), manager), memoryKey);
        state.goals = persistence.goals(name);
        state.goals.next = System.currentTimeMillis() + 3000;
        applyProfileModes(state);
        if (persistence.contains(name)) {
            long cooldown = persistence.defeatCooldown(name);
            if (cooldown > System.currentTimeMillis()) defeatCooldowns.put(memoryKey, cooldown);
            applySavedModes(state);
        }
        bots.put(bot.getUniqueId(), state);
        updateTicker();
        state.nextIdle = nextIdleDeadline(System.currentTimeMillis());
        if (!restoring) { persistence.capture(bot, bot.getLocation()); persistence.save(); }
        queueAffinityRefresh(state);
        Location spawnAt = bot.getLocation();
        AiMemoryRepository.Landmark spawn = new AiMemoryRepository.Landmark("出生点", spawnAt.getWorld().getName(), spawnAt.getBlockX(), spawnAt.getBlockY(), spawnAt.getBlockZ());
        queueMemory(() -> {
            try {
                longTerm.rememberSpawn(state.memoryKey, spawn);
                refreshLandmarks(state);
                String loadedSummary = longTerm.summary(state.memoryKey);
                if (!loadedSummary.isBlank() && !closed) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!closed && bots.get(state.id) == state) state.memorySummary = loadedSummary;
                    });
                }
            } catch (Exception e) { logMemory(e); }
        });
        return bot;
    }
    @Override public Player spawnNear(Player near, String name) { return spawn(near, name); }
    @Override public Player spawnAt(Location at, String name) { return spawn(at, name); }
    @Override public boolean removeByName(String name) {
        requireMainThread();
        for (State state : List.copyOf(bots.values())) {
            if (state.name.equalsIgnoreCase(name)) return remove(state.id);
        }
        if (persistence.contains(name)) { removeSaved(name); updateTicker(); return true; }
        return false;
    }
    @Override public int removeAll() {
        requireMainThread();
        int removed = 0;
        for (UUID id : List.copyOf(bots.keySet())) {
            if (remove(id)) removed++;
        }
        for (String key : persistence.names()) { removeSaved(key); removed++; }
        updateTicker();
        return removed;
    }
    @Override public List<AiSummary> list() {
        requireMainThread();
        long now = System.currentTimeMillis();
        boolean enabled = config.getBoolean("module.enabled", true);
        List<AiSummary> result = new ArrayList<>();
        for (State state : bots.values()) {
            Player bot = bot(state);
            if (bot == null) continue;
            result.add(new AiSummary(state.id, state.name, stateMode(state, enabled, now), state.body.task(), bot.getLocation()));
        }
        result.sort(Comparator.comparing(AiSummary::name));
        return List.copyOf(result);
    }
    @Override public Optional<Location> location(String name) {
        requireMainThread();
        for (State state : bots.values()) {
            if (state.name.equalsIgnoreCase(name)) {
                Player bot = bot(state);
                if (bot != null && bot.isValid()) return Optional.of(bot.getLocation());
            }
        }
        return Optional.empty();
    }
    @Override public boolean remove(UUID entityId) {
        requireMainThread();
        State state = bots.get(entityId);
        if (state == null) return false;
        removeSaved(state.name);
        discard(state);
        if (manager.aiHandle(entityId) == null) return false;
        state.body.stop();
        return manager.removeBot(entityId);
    }
    @Override public List<UUID> players() {
        requireMainThread();
        return bots.keySet().stream().filter(id -> manager.aiHandle(id) != null).toList();
    }
    private static void requireMainThread() {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("AI 玩家实体操作必须在主线程调用");
    }
    private String stateMode(State state, boolean enabled, long now) {
        return !enabled ? "停用" : state.sleeping ? "休眠" : (globalDegradedUntil > now || state.degradedUntil > now) ? "本地降级"
                : (globalDegradedUntil != 0 || state.degradedUntil != 0) ? "等待恢复探测" : state.inFlight ? "请求中" : "正常";
    }
    private String apiKey(AiProfileConfig profile) {
        if (profile != null) {
            if (profile.apiKey() != null && !profile.apiKey().isBlank()) return profile.apiKey().strip();
            if (profile.apiKeyEnv() != null && !profile.apiKeyEnv().isBlank()) {
                String pEnv = System.getenv(profile.apiKeyEnv().strip());
                if (pEnv != null && !pEnv.isBlank()) return pEnv.strip();
            }
        }
        String direct = config.getString("llm.api-key", "");
        if (direct != null && !direct.isBlank()) return direct.strip();
        String envName = config.getString("llm.api-key-env", "MLC_AI_API_KEY");
        if (envName == null || envName.isBlank()) return "";
        String env = System.getenv(envName.strip());
        return env == null ? "" : env.strip();
    }
    private String apiKey() {
        return apiKey(AiProfileConfig.EMPTY);
    }
    private AiProfileConfig profileFor(State state) {
        return profiles.getOrDefault(state.name.toLowerCase(Locale.ROOT), AiProfileConfig.EMPTY);
    }
    private void applyProfileModes(State state) {
        AiProfileConfig profile = profileFor(state);
        state.modeAutoEat = profile.resolveAutoEat(config.getBoolean("behavior.auto-eat", true));
        state.modeCollectDrops = profile.resolveCollectDrops(config.getBoolean("behavior.collect-drops", true));
        state.modeSelfDefense = profile.resolveSelfDefense(config.getBoolean("behavior.self-defense", true));
        state.modeStay = profile.resolveStay(config.getBoolean("behavior.stay", false));
        configureDescent(state);
    }
    private void configureDescent(State state) {
        boolean enabled = !state.modeStay && config.getBoolean("behavior.pillar-descent.enabled", true);
        state.body.descentLimit(enabled ? config.getInt("behavior.pillar-descent.max-blocks", 32) : 0);
    }
    private void applySavedModes(State state) {
        state.modeAutoEat = persistence.mode(state.name, "auto-eat", state.modeAutoEat);
        state.modeCollectDrops = persistence.mode(state.name, "collect-drops", state.modeCollectDrops);
        state.modeSelfDefense = persistence.mode(state.name, "self-defense", state.modeSelfDefense);
        state.modeStay = persistence.mode(state.name, "stay", state.modeStay);
        configureDescent(state);
    }
    @Override public void showStatus(CommandSender requester) {
        requireMainThread();
        long now = System.currentTimeMillis();
        globalRequests.removeIf(time -> now - time >= 60000);
        boolean enabled = config.getBoolean("module.enabled", true);
        String key = apiKey();
        String globalState = globalDegradedUntil > now ? "全局降级" : globalDegradedUntil != 0 ? "等待恢复" : "正常";
        requester.sendMessage("AI 玩家: " + (enabled ? "启用" : "停用") + "（" + globalState + "），实例 " + players().size()
                + "，模型密钥 " + (key.isEmpty() ? "未配置" : "已配置")
                + "，近一分钟总请求 " + globalRequests.size()
                + "，记忆队列 " + memoryWorker.getQueue().size() + "/256"
                + "，入队失败 " + memoryRejected.get() + "，记忆失败 " + memoryFailures.get()
                + "，模型失败 " + modelFailures.get() + "，并发请求 " + activeDecisions.get() + "。");
        for (State state : bots.values()) {
            if (manager.aiHandle(state.id) == null) continue;
            String mode = stateMode(state, enabled, now);
            long calls = state.requests.stream().filter(time -> now - time < 60000).count();
            requester.sendMessage(state.name + "：" + mode + "，任务 " + state.body.task() + "，近一分钟请求 " + calls + "。");
        }
    }
    @Override public void reload(CommandSender requester) {
        UUID requesterId = requester instanceof Player p ? p.getUniqueId() : null;
        long version = ++reloadVersion;
        workers.execute(() -> {
            ConfigReload result = readConfig();
            if (closed) return;
            try { Bukkit.getScheduler().runTask(plugin, () -> {
                if (closed || version != reloadVersion) return;
                if (result.failure() != null) {
                    plugin.getLogger().warning("AI 玩家配置重载失败: " + result.failure().getClass().getSimpleName());
                    sendCommandFeedback(requesterId, "AI 玩家配置格式或读取失败，请查看服务器日志。", false);
                    return;
                }
                config = result.config();
                profiles = result.profiles();
                globalDegradedUntil = 0;
                globalFailures = 0;
                healthProbeInFlight = false;
                for (State state : bots.values()) {
                    state.degradedUntil = 0;
                    state.failures = 0;
                    applyProfileModes(state);
                    applySavedModes(state);
                }
                pruneExpiredEvents();
                if (!config.getBoolean("autonomy.enabled",true)) for (State state : bots.values()) {
                    if (state.goals.current != null && !state.goals.current.order()) interruptWork(state);
                    state.goals.queue.removeIf(job -> !job.order());
                    state.goals.suspended.retainAll(state.goals.queue);
                }
                if (!config.getBoolean("module.enabled", true)) for (State state : bots.values()) {
                    ++state.generation;
                    cancelRequest(state);
                    state.goals.action = null;
                    state.goal = null;
                    state.craftGoal = null;
                    state.gatherGoal = null;
                    if (state.debounce != null) { state.debounce.cancel(); state.debounce = null; }
                    if (state.combatSummary != null) { state.combatSummary.cancel(); state.combatSummary = null; state.accumulatedDamage = 0; }
                    state.pending.clear(); state.pendingSocial.clear(); state.pendingSpeaker = null; state.pendingSpeakerName = null; state.pendingSpeakerAdmin = false;
                    if (manager.aiHandle(state.id) != null) state.body.stop();
                }
                restorePersistent();
                sendCommandFeedback(requesterId, "AI 玩家配置已重载。", false);
            }); } catch (RuntimeException ignored) { }
        });
    }
    @Override public void migrateMemory(CommandSender requester, String currentName, String legacyName) {
        requireMainThread();
        if (!requester.hasPermission("mlc.op")) throw new IllegalArgumentException("迁移 AI 记忆需要 mlc.op 权限。");
        if (!legacyName.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("旧名称格式无效。");
        State selected = bots.values().stream().filter(state -> state.name.equalsIgnoreCase(currentName))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("找不到正在运行的 AI 玩家。"));
        UUID requesterId = requester instanceof Player p ? p.getUniqueId() : null;
        String destination = selected.memoryKey;
        boolean queued = queueMemory(() -> {
            String message;
            try {
                boolean copied = longTerm.migrateLegacy(legacyName, destination);
                if (copied) { refreshLandmarks(selected); refreshAffinity(selected); }
                message = copied ? "旧 AI 记忆已复制；旧记录仍保留。" : "迁移未执行：旧记忆不存在或新角色已有记忆。";
            } catch (Exception failure) {
                logMemory(failure);
                message = "记忆迁移失败，旧记录未删除；请查看服务器日志。";
            }
            String result = message;
            if (!closed) try {
                Bukkit.getScheduler().runTask(plugin, () -> sendCommandFeedback(requesterId, result, true));
            } catch (RuntimeException ignored) { }
        });
        if (!queued) throw new IllegalArgumentException("记忆队列已满，请稍后重试。");
        requester.sendMessage("正在复制旧 AI 记忆……");
    }
    @Override public void forgetSocialMemory(CommandSender requester, String currentName, String playerId) {
        requireMainThread();
        if (!requester.hasPermission("mlc.op")) throw new IllegalArgumentException("清除 AI 记忆需要 mlc.op 权限。");
        State selected = bots.values().stream().filter(state -> state.name.equalsIgnoreCase(currentName))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("找不到正在运行的 AI 玩家。"));
        UUID target;
        try { target = UUID.fromString(playerId); }
        catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("玩家 UUID 格式无效。"); }
        if (selected.inFlight) invalidateInFlight(selected);
        ++selected.chatGeneration;
        for (SocialEvent event : List.copyOf(selected.pendingSocial)) {
            if (target.equals(event.sender())) {
                selected.pending.remove(event.payload());
                selected.pendingSocial.remove(event);
            }
        }
        refreshPendingSpeaker(selected);
        // Short-term entries are plain text and cannot be attributed reliably.
        selected.memory.clear();
        selected.lastInteractionMemory.remove(target);
        selected.recentAttackers.remove(target);
        UUID requesterId = requester instanceof Player p ? p.getUniqueId() : null;
        boolean queued = queueMemory(() -> {
            String message;
            try {
                message = longTerm.forgetSocial(selected.memoryKey, target) ? "已清除该玩家的社交记忆。" : "没有找到该玩家的社交记忆。";
                refreshAffinity(selected);
            } catch (Exception failure) {
                logMemory(failure);
                message = "清除社交记忆失败，请查看服务器日志。";
            }
            String result = message;
            if (!closed) try {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    sendCommandFeedback(requesterId, result, true);
                    if (bots.get(selected.id) == selected && !selected.pending.isEmpty()) dispatch(selected);
                });
            } catch (RuntimeException ignored) { }
        });
        if (!queued) throw new IllegalArgumentException("记忆队列已满，请稍后重试。");
        requester.sendMessage("正在清除 AI 社交记忆……");
    }
    private static void sendCommandFeedback(UUID requesterId, String message, boolean requireOp) {
        if (requesterId == null) {
            Bukkit.getConsoleSender().sendMessage(message);
            return;
        }
        Player online = Bukkit.getPlayer(requesterId);
        if (online != null && (!requireOp || online.hasPermission("mlc.op"))) online.sendMessage(message);
    }
    private ConfigReload readConfig() {
        try { return new ConfigReload(configStore.reload(), configStore.loadProfiles(), null); }
        catch (Exception failure) { return new ConfigReload(null, Map.of(), failure); }
    }
    private void pruneExpiredEvents() {
        long days = Math.max(0, Math.min(3650, config.getLong("privacy.event-retention-days", 0)));
        if (days == 0) return;
        long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days);
        queueMemory(() -> {
            try { longTerm.pruneInteractionEvents(cutoff); }
            catch (Exception failure) { logMemory(failure); }
        });
    }
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void chat(AsyncChatEvent event) {
        if (closed || bots.isEmpty()) return;
        UUID sender = event.getPlayer().getUniqueId();
        String rawMessage = PlainTextComponentSerializer.plainText().serialize(event.message());
        State own = bots.get(sender);
        if (own != null) {
            PendingChat pending = own.outboundChats.pollFirst();
            if (pending != null) {
                if (Bukkit.isPrimaryThread()) recordBotChat(own, pending, rawMessage);
                else if (!closed) {
                    try { Bukkit.getScheduler().runTask(plugin, () -> recordBotChat(own, pending, rawMessage)); }
                    catch (RuntimeException ignored) { }
                }
            }
            return;
        }
        String copy = rawMessage.length() > 500 ? rawMessage.substring(0, 500) : rawMessage;
        if (!closed) {
            try { Bukkit.getScheduler().runTask(plugin, () -> receive(sender, copy)); }
            catch (RuntimeException ignored) { }
        }
    }
    private void recordBotChat(State state, PendingChat pending, String message) {
        if (closed || bots.get(state.id) != state || state.chatGeneration != pending.chatGeneration()
                || !config.getBoolean("module.enabled", true)) return;
        String actual = message.length() > 500 ? message.substring(0, 500) : message;
        remember(state, "我: " + actual);
        if (pending.firstPart() && pending.speaker() != null && pending.speakerName() != null && pending.impression() != null) {
            queueMemory(() -> {
                try { longTerm.updateImpression(state.memoryKey, pending.speaker(), pending.speakerName(), pending.impression(), pending.affinityDelta()); refreshAffinity(state); }
                catch (Exception e) { logMemory(e); }
            });
        }
    }
    private static boolean isAdmin(Player player) {
        return player != null && (player.isOp() || player.hasPermission("mlc.op"));
    }
    private void receive(UUID senderId, String message) {
        if (closed || !config.getBoolean("module.enabled", true)) return;
        Player sender = Bukkit.getPlayer(senderId);
        if (sender == null) return;
        boolean senderIsAi = BotIdentity.isBot(sender);
        if (senderIsAi && (!bots.containsKey(senderId) || !config.getBoolean("multi-agent.enabled", true))) return;
        boolean admin = !senderIsAi && isAdmin(sender);
        if (!senderIsAi && routeMiningOrder(sender, message)) return;
        double multiRadius = Math.max(4, Math.min(64, config.getDouble("multi-agent.chat-radius", 16.0)));
        long multiCooldownMs = Math.max(1000, config.getLong("multi-agent.cooldown-ms", 6000L));
        int maxAiTurns = Math.max(1, config.getInt("multi-agent.max-consecutive-turns", 3));
        for (State state : List.copyOf(bots.values())) {
            if (state.id.equals(senderId)) continue;
            Player bot = bot(state);
            if (bot == null || !bot.isValid()) { discard(state); continue; }
            if (!bot.getWorld().equals(sender.getWorld())) continue;
            double distSq = bot.getLocation().distanceSquared(sender.getLocation());
            boolean mentioned = message.toLowerCase(Locale.ROOT).contains(bot.getName().toLowerCase(Locale.ROOT));
            if (senderIsAi) {
                if (distSq > multiRadius * multiRadius && !mentioned) continue;
                long now = System.currentTimeMillis();
                Long lastPair = state.aiChatCooldown.get(senderId);
                if (lastPair != null && now - lastPair < multiCooldownMs) continue;
                if (state.consecutiveAiTurns >= maxAiTurns) continue;
                state.aiChatCooldown.put(senderId, now);
                state.consecutiveAiTurns++;
                enqueueSocial(state, new SocialEvent(senderId, sender.getName(), false,
                        "AI_PEER_CHAT " + sender.getName() + ": " + message), now);
                continue;
            }
            if (distSq > 1024 && !mentioned) continue;
            long now = System.currentTimeMillis();
            wake(state, now);
            state.consecutiveAiTurns = 0;
            state.actionNudgeCount = 0;
            state.autoFollowUpCount = 0;
            state.lastHumanText = message;
            String senderName = sender.getName();
            if (rememberInteraction(state, senderId, now)) {
                String memoryText = config.getBoolean("privacy.store-chat-in-memory", false) ? message : "";
                queueMemory(() -> { try { longTerm.interaction(state.memoryKey, senderId, senderName, memoryText); } catch (Exception e) { logMemory(e); } });
            }
            enqueueSocial(state, new SocialEvent(senderId, sender.getName(), admin, sender.getName() + ": " + message), now);
        }
    }
    private boolean routeMiningOrder(Player sender, String message) {
        State selected = null;
        AiMiningOrder order = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (State state : bots.values()) {
            Player player = bot(state);
            if (state.dying || player == null || !player.isValid() || player.isDead()
                    || !player.getWorld().equals(sender.getWorld())) continue;
            AiMiningOrder parsed = AiMiningOrder.parse(message, player.getName());
            if (parsed == null) continue;
            double distance = player.getLocation().distanceSquared(sender.getLocation());
            if (distance > 1024 && !message.toLowerCase(Locale.ROOT).contains(player.getName().toLowerCase(Locale.ROOT))) continue;
            if (distance < nearest) {
                selected = state;
                order = parsed;
                nearest = distance;
            }
        }
        if (selected == null) return false;
        startMiningOrder(selected, sender, order);
        return true;
    }

    private void startMiningOrder(State state, Player sender, AiMiningOrder order) {
        long now = System.currentTimeMillis();
        wake(state, now);
        state.nextIdle = nextIdleDeadline(now);
        if (order.count() > 64 || state.modeStay || state.goals.paused || state.goal != null || state.body.emergency()
                || state.body.inCombat() || state.body.surfacing()) {
            sender.sendMessage(state.name + "： " + (order.count() > 64 ? "每次最多采集 64 个。"
                    : state.modeStay ? AiMiningOrder.failure("STAY") : "当前任务尚未结束，采矿请求未启动。"));
            return;
        }
        ++state.chatGeneration;
        try {
            Player player = bot(state);
            int target = AiResourceHelper.countResourceInInventory(player,order.resource()) + order.count();
            submit(state,player,new Job(Kind.GATHER,order.resource(),target,sender.getUniqueId(),
                    sender.getName(),85,order.count(),order.deliver()));
        } catch (ActionUnavailable rejected) {
            sender.sendMessage(state.name + "：无法加入任务队列，任务重复或队列已满。");
            return;
        }
        if (state.goals.current != null) {
            boolean queued = state.goals.queue.stream().anyMatch(j -> sender.getUniqueId().equals(j.owner())
                    && j.key().equals(order.resource()) && j.requested() == order.count());
            if (queued) {
                sender.sendMessage(state.name + "：采矿委托已排队。");
                plugin.getLogger().info(state.name+" MINING_QUEUED "+order);
                return;
            }
            plugin.getLogger().info(state.name + " MINING_STARTED " + order + " " + state.body.taskDescription());
            sender.sendMessage(state.name + "：已接到采矿任务，目标 " + order.count() + "，正在"
                    + ("TUNNEL".equals(state.body.task()) ? "检查矿道入口。" : "安排工具和任务队列。"));
        }
    }

    private void miningResult(State state, GatherGoal goal, String event, String text) {
        plugin.getLogger().info(state.name + " " + event);
        Player sender = goal.requester == null ? null : Bukkit.getPlayer(goal.requester);
        if (sender != null) sender.sendMessage(state.name + "：" + text);
    }

    private void enqueueSocial(State state, SocialEvent social, long now) {
        state.nextIdle = nextIdleDeadline(now);
        if (state.pendingSocial.isEmpty()) state.firstMessage = now;
        if (state.pending.size() < 10) {
            state.pending.add(social.payload()); state.pendingSocial.add(social); refreshPendingSpeaker(state);
        }
        if (state.debounce != null) state.debounce.cancel();
        long debounce = Math.max(50, Math.min(10000, config.getLong("event-engine.chat-debounce-ms", 1200)));
        long delay = Math.max(1, Math.min(debounce, Math.max(50, debounce * 2) - (now - state.firstMessage)) / 50);
        state.debounce = Bukkit.getScheduler().runTaskLater(plugin, () -> { state.debounce = null; dispatch(state); }, delay);
    }
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void interacted(PlayerInteractEntityEvent event) {
        if (closed || !config.getBoolean("module.enabled", true) || BotIdentity.isBot(event.getPlayer())) return;
        State state = bots.get(event.getRightClicked().getUniqueId());
        if (state != null) noticeGesture(state, event.getPlayer(), "PLAYER_INTERACTION");
    }
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void animation(PlayerArmSwingEvent event) {
        if (closed || !config.getBoolean("module.enabled", true) || BotIdentity.isBot(event.getPlayer())
                || event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        for (State state : List.copyOf(bots.values())) {
            Player bot = bot(state);
            if (bot == null || !bot.isValid() || !bot.getWorld().equals(player.getWorld())
                    || bot.getLocation().distanceSquared(player.getLocation()) > 64) continue;
            var towardBot = bot.getEyeLocation().toVector().subtract(player.getEyeLocation().toVector());
            if (towardBot.lengthSquared() < .01 || player.getEyeLocation().getDirection().dot(towardBot.normalize()) < .9) continue;
            noticeGesture(state, player, "PLAYER_WAVE");
        }
    }
    private void noticeGesture(State state, Player sender, String type) {
        Player bot = bot(state);
        if (bot == null || !bot.isValid() || !bot.getWorld().equals(sender.getWorld())
                || bot.getLocation().distanceSquared(sender.getLocation()) > 64
                || !AiPerception.visible(bot.getEyeLocation(), sender.getEyeLocation())) return;
        UUID senderId = sender.getUniqueId(); long now = System.currentTimeMillis();
        wake(state, now);
        Long last = state.gestureCooldown.get(senderId);
        if (last != null && now - last < 5000) return;
        if (last == null && state.gestureCooldown.size() >= 128) state.gestureCooldown.remove(state.gestureCooldown.keySet().iterator().next());
        state.gestureCooldown.put(senderId, now);
        if (state.body.idle()) state.body.look(sender.getEyeLocation());
        enqueueSocial(state, new SocialEvent(senderId, sender.getName(), isAdmin(sender), type + " sender=" + sender.getName()), now);
    }
    private static boolean scriptActive(State state) {
        return state.goals.paused || state.goals.current != null || state.goal != null || state.gatherGoal != null || state.craftGoal != null
                || "TUNNEL".equals(state.body.task()) || "DESCEND".equals(state.body.task());
    }

    private void dispatch(State state) {
        if (closed || state.sleeping || !config.getBoolean("module.enabled", true) || state.pending.isEmpty() || state.debounce != null) return;
        if (state.inFlight) return; // completion schedules the accumulated messages
        long now = System.currentTimeMillis();
        state.requests.removeIf(t -> now - t >= 60000);
        globalRequests.removeIf(t -> now - t >= 60000);
        int limit = Math.max(1, config.getInt("llm.rate-limit-per-minute", 10));
        if (now < globalDegradedUntil || now < state.degradedUntil) { unavailableReply(state, now, !state.pendingSocial.isEmpty()); clearPending(state); return; }
        boolean probe = state.pending.size() == 1 && state.pending.getFirst().equals("HEALTH_CHECK");
        if (probe && healthProbeInFlight) { clearPending(state); return; }
        if (globalRequests.size() >= limit) {
            state.pending.removeIf(e -> e.startsWith("IDLE ") || e.startsWith("STATE_CHANGE ") || e.equals("HEALTH_CHECK"));
            if (!state.pending.isEmpty() && state.debounce == null) {
                long wait = Math.max(1, (globalRequests.getFirst() + 60000 - now + 49) / 50);
                state.debounce = Bukkit.getScheduler().runTaskLater(plugin, () -> { state.debounce = null; dispatch(state); }, wait);
            }
            return;
        }
        AiProfileConfig profile = profileFor(state);
        String key = apiKey(profile);
        if (key.isEmpty()) { unavailableReply(state, now, !state.pendingSocial.isEmpty()); clearPending(state); return; }
        int maxConcurrent = Math.max(1, Math.min(32, config.getInt("llm.max-concurrent-requests", 4)));
        if (activeDecisions.get() >= maxConcurrent) {
            state.debounce = Bukkit.getScheduler().runTaskLater(plugin, () -> { state.debounce = null; dispatch(state); }, 20L);
            return;
        }
        Player bot = bot(state);
        if (bot == null || !bot.isValid()) { discard(state); return; }
        boolean recovering = (globalDegradedUntil != 0 && now >= globalDegradedUntil) || (state.degradedUntil != 0 && now >= state.degradedUntil);
        String input = String.join("\n", state.pending); state.pending.clear();
        state.scriptAtDispatch = scriptActive(state);
        state.inFlightSocial = List.copyOf(state.pendingSocial); state.pendingSocial.clear(); state.socialRequeued = false;
        UUID requestSpeaker = state.pendingSpeaker; String requestSpeakerName = state.pendingSpeakerName;
        state.pendingSpeaker = null; state.pendingSpeakerName = null; state.pendingSpeakerAdmin = false;
        state.snapshot = AiPerception.capture(bot, state.body.taskDescription(), config.getDouble("event-engine.perception-radius", 24));
        AiPerception.Snapshot snapshot = state.snapshot;
        List<String> history = List.copyOf(state.memory);
        String endpoint = profile.resolveEndpoint(config.getString("llm.endpoint", ""));
        String model = profile.resolveModel(config.getString("llm.model", ""));
        String persona = profile.resolvePersona(config.getString("persona.style", "性格随和，说话简短口语化。"));
        JsonObject scratchpad = buildScratchpad(state, bot);
        AiAffinityCombat fight = state.affinityCombat;
        JsonObject combatContext = fight != null && state.body.fighting(fight.targetId())
                ? fight.snapshot(state.affinity.getOrDefault(fight.targetId(), 50)) : null;
        boolean includeCoordinates = config.getBoolean("privacy.send-coordinates", false);
        boolean includeSocialMemory = config.getBoolean("privacy.send-social-memory", true);
        boolean storeChatMemory = config.getBoolean("privacy.store-chat-in-memory", false);
        boolean allowInsecureHttp = config.getBoolean("llm.allow-insecure-http", false);
        String toolChoice = config.getString("llm.tool-choice", "required");
        int timeout = Math.max(1000, Math.min(60000, config.getInt("llm.timeout-ms", 20000)));
        if (probe) healthProbeInFlight = true;
        state.requests.add(now); globalRequests.add(now); state.inFlight = true;
        long generation = ++state.generation;
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        CompletableFuture<String> memories = new CompletableFuture<>();
        if (!queueMemory(() -> {
            try {
                List<AiMemoryRepository.Landmark> points = longTerm.landmarks(state.memoryKey);
                Object landmarks = includeCoordinates ? points : points.stream()
                        .map(point -> Map.of("label", point.label(), "world", point.world())).toList();
                Object social = includeSocialMemory ? longTerm.social(state.memoryKey) : List.of();
                Object recentInteractions = includeSocialMemory && storeChatMemory
                        ? longTerm.recentInteractions(state.memoryKey, 12) : List.of();
                String summary = includeSocialMemory ? longTerm.summary(state.memoryKey) : "";
                memories.complete(new Gson().toJson(Map.of(
                        "social", social,
                        "recent_interactions", recentInteractions,
                        "summary", summary,
                        "landmarks", landmarks)));
            }
            catch (Exception e) { logMemory(e); memories.complete("{}"); }
        })) memories.complete("{}");
        DecisionJob job = new DecisionJob(() -> {
            List<AiIntent> answer = null; Exception failure = null;
            try {
                String memory = "{}";
                try { memory = memories.get(Math.min(1000, timeout / 4), TimeUnit.MILLISECONDS); }
                catch (TimeoutException ignored) { /* proceed without delayed long-term memory */ }
                long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0) throw new java.net.http.HttpTimeoutException("decision deadline exceeded");
                int remainingMillis = (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                answer = llm.request(endpoint, key, model, persona, AiPromptAssembler.snapshot(snapshot, includeCoordinates, scratchpad, combatContext),
                        history, input, memory, remainingMillis, allowInsecureHttp, toolChoice, includeCoordinates);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt(); failure = interrupted;
            } catch (Exception e) { failure = e; }
            List<AiIntent> result = answer; Exception error = failure;
            if (!closed) try { Bukkit.getScheduler().runTask(plugin, () -> complete(state, generation, input, requestSpeaker, requestSpeakerName, probe, recovering, result, error)); }
            catch (RuntimeException ignored) { /* plugin shutting down */ }
        });
        state.requestTask = job;
        try { workers.execute(job); }
        catch (RejectedExecutionException rejected) {
            job.cancel(false);
            if (probe) healthProbeInFlight = false;
            invalidateInFlight(state);
            plugin.getLogger().warning("AI 玩家请求队列不可用。");
        }
    }
    /** Release a request slot only after a running task actually exits, even when cancelled. */
    private final class DecisionJob extends FutureTask<Void> {
        private final AtomicBoolean started = new AtomicBoolean();
        private final AtomicBoolean released = new AtomicBoolean();
        DecisionJob(Runnable task) { super(task, null); activeDecisions.incrementAndGet(); }
        @Override public void run() {
            started.set(true);
            try { super.run(); } finally { release(); }
        }
        @Override protected void done() { if (!started.get()) release(); }
        private void release() { if (released.compareAndSet(false, true)) activeDecisions.decrementAndGet(); }
    }
    private static void clearPending(State state) {
        state.pending.clear(); state.pendingSocial.clear(); state.pendingSpeaker = null; state.pendingSpeakerName = null; state.pendingSpeakerAdmin = false;
    }
    private void unavailableReply(State state, long now, boolean addressed) {
        if (!addressed || now - state.lastUnavailableNotice < 30000) return;
        Player bot = bot(state);
        if (bot == null || !bot.isValid()) return;
        state.lastUnavailableNotice = now;
        PendingChat pending = new PendingChat(state.chatGeneration, null, null, null, 0, false, now);
        state.outboundChats.addLast(pending);
        try { state.body.sendChat("我现在暂时没法回应，稍后再聊吧。"); }
        catch (RuntimeException failure) {
            state.outboundChats.remove(pending);
            plugin.getLogger().warning("AI 玩家聊天发送失败: " + failure.getClass().getSimpleName());
        }
    }
    record AiIntent(String name, JsonObject arguments) { }
    private static final class Goal {
        final String description;
        final UUID requester;
        final String requesterName;
        final ArrayDeque<AiIntent> remaining;
        long deadline;
        AiIntent current;
        UUID runningTask;
        int interruptions;
        int retries;
        long notBefore;
        boolean pausedBySleep;

        Goal(String description, UUID requester, String requesterName, List<AiIntent> steps) {
            this.description = description; this.requester = requester; this.requesterName = requesterName;
            this.remaining = new ArrayDeque<>(steps); this.deadline = System.currentTimeMillis() + 10 * 60_000L;
        }
    }
    private static final class CraftGoal {
        final Material target;
        final int targetAdditional;
        final int baselineCount;
        final UUID requester;
        final String requesterName;
        boolean pausedBySleep;
        AiResourceScript resources = new AiResourceScript();
        boolean resumeSmelting;
        final AiFacilities.Tables tables = new AiFacilities.Tables();
        long deadline = System.currentTimeMillis() + 6 * 60_000L;
        int steps;
        int retries;
        UUID runningTask;

        CraftGoal(Material target, int targetAdditional, int baselineCount, UUID requester, String requesterName) {
            this.target = target;
            this.targetAdditional = Math.max(1, targetAdditional);
            this.baselineCount = baselineCount;
            this.requester = requester;
            this.requesterName = requesterName;
        }
    }
    private static final class GatherGoal {
        final String resourceKey;
        final int targetAdditional;
        final int baselineCount;
        final UUID requester;
        final String requesterName;
        boolean pausedBySleep;
        AiResourceScript resources = new AiResourceScript();
        long deadline = System.currentTimeMillis() + 5 * 60_000L;
        int steps;
        int retries;
        UUID runningTask;

        GatherGoal(String resourceKey, int targetAdditional, int baselineCount, UUID requester, String requesterName) {
            this.resourceKey = resourceKey;
            this.targetAdditional = Math.max(1, targetAdditional);
            this.baselineCount = baselineCount;
            this.requester = requester;
            this.requesterName = requesterName;
        }
    }
    private void complete(State state, long generation, String input, UUID speaker, String speakerName, boolean probe, boolean recovering, List<AiIntent> replies, Exception error) {
        if (probe) healthProbeInFlight = false;
        if (closed || bots.get(state.id) != state) return;
        if (generation != state.generation) return;
        state.inFlight = false;
        state.requestTask = null;
        boolean playerRequest = !state.inFlightSocial.isEmpty();
        List<SocialEvent> requestEvents = state.inFlightSocial;
        state.inFlightSocial = List.of(); state.socialRequeued = false;
        if (error != null) {
            modelFailures.incrementAndGet();
            if (!(error instanceof InvalidLlmResponseException)) {
                boolean immediateTrip = error instanceof LlmHttpException httpErr
                        && (httpErr.statusCode == 401 || httpErr.statusCode == 403);
                if (recovering || ++globalFailures >= 3 || immediateTrip) {
                    globalDegradedUntil = System.currentTimeMillis() + 60000;
                    globalFailures = 0;
                }
            }
            String msg = error.getMessage() == null ? "" : error.getMessage().replaceAll("[\\p{Cntrl}]+", " ").strip();
            if (msg.length() > 160) msg = msg.substring(0, 160) + "…";
            plugin.getLogger().warning("AI 玩家请求失败: " + error.getClass().getSimpleName() + (msg.isEmpty() ? "" : " - " + msg));
            unavailableReply(state, System.currentTimeMillis(), playerRequest);
        } else if (probe) {
            globalFailures = 0; globalDegradedUntil = 0;
            state.failures = 0; state.degradedUntil = 0;
        } else {
            globalFailures = 0; globalDegradedUntil = 0;
            state.failures = 0; state.degradedUntil = 0; remember(state, input);
            boolean hasAction = replies.stream().anyMatch(intent -> !"chat_reply".equals(intent.name()));
            if (hasAction) state.actionErrorRetries = 0;
            // A chat reply may arrive between script steps or after completion.
            boolean locked = state.scriptAtDispatch || scriptActive(state);
            boolean human = requestEvents.stream().anyMatch(event -> !event.text().startsWith("AI_PEER_CHAT "));
            boolean report = !playerRequest && input.lines().anyMatch(line -> line.startsWith("GATHER_")
                    || line.startsWith("CRAFT_") || line.startsWith("GOAL_") || line.startsWith("TASK_EVENT "));
            boolean bodyActionAccepted = false;
            for (AiIntent intent : replies) {
                boolean bodyAction = AiToolSchemas.SURFACING_BLOCKED_TOOLS.contains(intent.name());
                boolean personal = state.goals.current != null && !state.goals.current.order()
                        && state.goals.current.priority() < 90 && !"SMELT".equals(state.body.task());
                boolean replace = human && personal && bodyAction && !bodyActionAccepted && !state.body.inCombat()
                        && !state.body.surfacing() && !state.body.emergency() && !"cancel_task".equals(intent.name());
                boolean order = human && !state.goals.paused && state.goal == null
                        && ("gather_resource".equals(intent.name()) || "craft_goal".equals(intent.name()));
                if (!replace && !order && !(human && "set_mode".equals(intent.name())) && (locked || report || scriptActive(state)) && !AiToolSchemas.allowedDuringScript(intent.name(), human)) {
                    remember(state, "SCRIPT_ACTION_SKIPPED " + intent.name());
                    continue;
                }
                if (bodyAction && bodyActionAccepted) {
                    remember(state, "ACTION_SKIPPED only one body action per response");
                    continue;
                }
                try {
                    UUID replySpeaker = speaker;
                    String replyName = speakerName;
                    if ("chat_reply".equals(intent.name()) && intent.arguments().has("reply_to_event_id")) {
                        JsonElement replyId = intent.arguments().get("reply_to_event_id");
                        if (!replyId.isJsonPrimitive() || !replyId.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("reply target");
                        String eventId = replyId.getAsString();
                        SocialEvent match = requestEvents.stream().filter(event -> event.eventId().toString().equals(eventId)).findFirst().orElse(null);
                        if (match != null) {
                            replySpeaker = match.sender();
                            replyName = match.name();
                        }
                    }
                    if (replace && !order) interruptWork(state);
                    UUID previousTask = state.body.taskId();
                    execute(state, intent, replySpeaker, replyName);
                    if (bodyAction) bodyActionAccepted = true;
                    if (state.body.taskId() != null && !state.body.taskId().equals(previousTask)) {
                        state.body.taskRequester(speaker);
                        if (!"set_goal".equals(intent.name()) && state.goal != null) {
                            remember(state, "GOAL_CANCELLED replaced by new task");
                            state.goal = null;
                        }
                        if (state.goals.current == null && !"craft_goal".equals(intent.name()) && state.craftGoal != null && !"set_goal".equals(intent.name())) {
                            state.craftGoal = null;
                        }
                        if (!"gather_resource".equals(intent.name()) && state.gatherGoal != null && !"set_goal".equals(intent.name())) {
                            state.gatherGoal = null;
                        }
                    }
                }
                catch (ActionUnavailable unavailable) {
                    String errMsg = "ACTION_UNAVAILABLE " + intent.name() + " " + unavailable.getMessage();
                    plugin.getLogger().info("AI 玩家 " + state.name + " 动作暂不可用: " + errMsg);
                    remember(state, errMsg);
                    if (state.actionErrorRetries < 2 && state.pending.size() < 10) {
                        state.actionErrorRetries++;
                        state.pending.add(errMsg);
                    }
                }
                catch (RuntimeException invalid) {
                    String msg = invalid.getMessage() == null ? "" : invalid.getMessage();
                    String errMsg = "ACTION_INVALID " + intent.name() + (msg.isEmpty() ? "" : " " + msg);
                    plugin.getLogger().warning("AI 玩家动作格式无效: " + invalid.getClass().getSimpleName() + (msg.isEmpty() ? "" : " - " + msg));
                    remember(state, errMsg);
                    if (state.actionErrorRetries < 2 && state.pending.size() < 10) {
                        state.actionErrorRetries++;
                        state.pending.add(errMsg);
                    }
                }
            }
            if (playerRequest && !hasAction && state.craftGoal == null && state.gatherGoal == null
                    && state.goal == null && "IDLE".equals(state.body.task())
                    && state.actionNudgeCount < 1 && state.pending.size() < 10
                    && AiResourceHelper.looksActionableInstruction(state.lastHumanText)) {
                state.actionNudgeCount++;
                state.pending.add("ACTION_REQUIRED: 玩家要求了实际操作，但你只回复了文本；请立刻调用 craft_goal / gather_resource / set_goal / move_to_target / combat_response 等工具执行。");
            }
        }
        if (!state.pending.isEmpty()) dispatch(state);
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void observeBlockBreak(org.bukkit.event.block.BlockBreakEvent event) {
        State state = bots.get(event.getPlayer().getUniqueId());
        if (state != null) state.body.observeBreak(event);
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void damaged(EntityDamageEvent event) {
        State state = bots.get(event.getEntity().getUniqueId());
        if (state == null || !config.getBoolean("module.enabled", true) || !(event.getEntity() instanceof Player bot)) return;
        wake(state, System.currentTimeMillis());
        Entity attacker = event instanceof EntityDamageByEntityEvent by ? by.getDamager() : null;
        if (attacker instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) attacker = shooter;
        if (attacker instanceof Player player && !BotIdentity.isBot(player)) {
            UUID attackerId = player.getUniqueId(); String attackerName = player.getName();
            state.recentAttackers.entrySet().removeIf(entry -> System.currentTimeMillis() - entry.getValue() > 30000);
            if (state.recentAttackers.size() >= 128 && !state.recentAttackers.containsKey(attackerId)) {
                state.recentAttackers.remove(state.recentAttackers.keySet().iterator().next());
            }
            state.recentAttackers.put(attackerId, System.currentTimeMillis());
            queueMemory(() -> { try { longTerm.adjustAffinity(state.memoryKey, attackerId, attackerName, -20, "曾经攻击过我"); refreshAffinity(state); } catch (Exception e) { logMemory(e); } });
        }
        if (state.body.surfacing()) {
            // Preserve immediate breathing while recording the hit and invalidating stale decisions.
        } else if (state.modeSelfDefense && attacker instanceof LivingEntity living && living.getWorld().equals(bot.getWorld())
                && bot.getLocation().distanceSquared(living.getLocation()) <= 24 * 24) {
            if (!AiPerception.visible(bot.getEyeLocation(), living.getEyeLocation())) {
                state.body.look(living.getEyeLocation());
            }
            state.body.fight(living.getUniqueId(), lowHealth(bot, event.getFinalDamage()), tick);
        } else if (lowHealth(bot, event.getFinalDamage()) && bot.getFoodLevel() < 20 && AiBody.hasFood(bot)) state.body.eat(tick);
        else state.body.escapeHazard(tick);
        // Every new hit invalidates a decision started before it, even inside a coalescing window.
        if (state.inFlight) invalidateInFlight(state); else ++state.generation;
        state.accumulatedDamage += event.getFinalDamage();
        state.lastAttacker = attacker == null ? event.getCause().name() : attacker.getType().name();
        if (state.combatSummary == null) {
            state.combatSummary = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                state.combatSummary = null;
                Player current = bot(state);
                double damage = state.accumulatedDamage; state.accumulatedDamage = 0;
                if (current == null || bots.get(state.id) != state) return;
                urgent(state, "COMBAT_SUMMARY attacker=" + state.lastAttacker + " damage=" + Math.round(damage * 10) / 10.0 + " hp=" + current.getHealth());
            }, Math.max(1, Math.min(100, config.getLong("event-engine.combat-coalesce-ms", 2000) / 50)));
            long now = System.currentTimeMillis();
            if (now - state.lastDanger >= 1500) {
                state.lastDanger = now;
                urgent(state, "DANGER damage=" + Math.round(event.getFinalDamage() * 10) / 10.0 + " cause=" + event.getCause().name());
            }
        }
    }
    @EventHandler(priority = EventPriority.MONITOR)
    public void toolBreak(PlayerItemBreakEvent event) {
        State state = bots.get(event.getPlayer().getUniqueId());
        if (state != null && config.getBoolean("module.enabled", true)) {
            stateChange(state, "TOOL_BROKEN " + event.getBrokenItem().getType().name(), System.currentTimeMillis());
        }
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent event) {
        State state = bots.get(event.getEntity().getUniqueId());
        if (state == null || !config.getBoolean("module.enabled", true)) return;
        UUID throwerId = event.getItem().getThrower();
        if (throwerId == null) return;
        Player thrower = Bukkit.getPlayer(throwerId);
        if (thrower == null || BotIdentity.isBot(thrower)) return;
        String name = thrower.getName(); String item = event.getItem().getItemStack().getType().name();
        queueMemory(() -> { try { longTerm.adjustAffinity(state.memoryKey, throwerId, name, 1, "赠送过我 " + item); refreshAffinity(state); } catch (Exception e) { logMemory(e); } });
        enqueueSocial(state, new SocialEvent(throwerId, name, isAdmin(thrower), "PLAYER_GIFT sender=" + name + " item=" + item), System.currentTimeMillis());
    }
    private static boolean rememberInteraction(State state, UUID player, long now) {
        Long previous = state.lastInteractionMemory.get(player);
        if (previous != null && now - previous < 3000) return false;
        if (state.lastInteractionMemory.size() >= 128 && previous == null) {
            state.lastInteractionMemory.remove(state.lastInteractionMemory.keySet().iterator().next());
        }
        state.lastInteractionMemory.put(player, now);
        return true;
    }
    private void stateChange(State state, String description, long now) {
        remember(state, description);
        state.nextIdle = nextIdleDeadline(now);
        if (now - state.lastPriority < 5000) return;
        state.lastPriority = now;
        if (state.pending.size() < 10) state.pending.add("STATE_CHANGE " + description);
        dispatch(state);
    }
    private void urgent(State state, String event) {
        if (closed || !config.getBoolean("module.enabled", true)) return;
        state.nextIdle = nextIdleDeadline(System.currentTimeMillis());
        if (state.inFlight) invalidateInFlight(state); else ++state.generation;
        state.pending.add(0, event);
        if (state.pending.size() > 10) {
            String dropped = state.pending.removeLast();
            for (int i = state.pendingSocial.size() - 1; i >= 0; i--) {
                if (state.pendingSocial.get(i).payload().equals(dropped)) { state.pendingSocial.remove(i); break; }
            }
            refreshPendingSpeaker(state);
        }
        if (state.debounce != null) { state.debounce.cancel(); state.debounce = null; }
        if (!state.inFlight) dispatch(state);
    }
    /** Preserve social input once if an emergency invalidates its in-flight decision. */
    private static void invalidateInFlight(State state) {
        if (!state.socialRequeued) {
            for (SocialEvent social : state.inFlightSocial) {
                if (state.pending.size() >= 9) break; // reserve one slot for the emergency
                state.pending.add(social.payload()); state.pendingSocial.add(social);
            }
            state.socialRequeued = true;
            refreshPendingSpeaker(state);
        }
        ++state.generation;
        cancelRequest(state);
    }
    private static void cancelRequest(State state) {
        Future<?> request = state.requestTask;
        state.requestTask = null;
        state.inFlight = false;
        state.inFlightSocial = List.of();
        state.socialRequeued = false;
        if (request != null) request.cancel(true);
    }
    private void discard(State state) {
        if (!bots.remove(state.id, state)) return;
        updateTicker();
        ++state.generation;
        cancelRequest(state);
        if (state.debounce != null) state.debounce.cancel();
        if (state.combatSummary != null) state.combatSummary.cancel();
        state.goal = null;
        manager.stopCombat(state.id);
        if (permissionUsers != null) permissionUsers.release(state.id);
    }
    private static void refreshPendingSpeaker(State state) {
        state.pendingSpeaker = null; state.pendingSpeakerName = null; state.pendingSpeakerAdmin = false;
        for (SocialEvent social : state.pendingSocial) {
            if (state.pendingSpeaker == null || social.admin() || !state.pendingSpeakerAdmin) {
                state.pendingSpeaker = social.sender();
                state.pendingSpeakerName = social.name();
                state.pendingSpeakerAdmin = social.admin();
            }
        }
    }
    private void wake(State state, long now) {
        state.lastHumanSeen = now;
        if (state.sleeping) {
            long paused = Math.max(0, now - state.sleepStarted);
            if (state.goal != null) state.goal.deadline += paused;
            if (state.craftGoal != null) state.craftGoal.deadline += paused;
            if (state.gatherGoal != null) state.gatherGoal.deadline += paused;
            state.sleeping = false;
            manager.setAiChunkLoading(state.id, true);
        }
    }
    private boolean manageIdleLifecycle(State state, Player bot, long now) {
        if (tick % 20 != 0) return state.sleeping;
        if ((state.goals.current != null && state.goals.current.order() || state.goals.queue.stream().anyMatch(Job::order)) && !state.goals.paused && !state.modeStay) {
            wake(state,now);
            return false;
        }
        int radius = Math.max(8, Math.min(128, config.getInt("lifecycle.nearby-player-radius", 32)));
        boolean nearby = Bukkit.getOnlinePlayers().stream().anyMatch(player -> !BotIdentity.isBot(player)
                && player.isOnline() && player.getWorld().equals(bot.getWorld())
                && player.getLocation().distanceSquared(bot.getLocation()) <= (double) radius * radius);
        if (nearby) { wake(state, now); return false; }
        long elapsed = Math.max(0, now - state.lastHumanSeen);
        long removeAfter = Math.max(0, Math.min(604800, config.getLong("lifecycle.remove-after-seconds", 0))) * 1000L;
        if (removeAfter > 0 && elapsed >= removeAfter) { remove(state.id); return true; }
        long sleepAfter = Math.max(0, Math.min(604800, config.getLong("lifecycle.sleep-after-seconds", 300))) * 1000L;
        if (sleepAfter > 0 && elapsed >= sleepAfter && !state.sleeping) {
            if (state.goal != null && state.goal.runningTask != null) state.goal.pausedBySleep = true;
            if (state.craftGoal != null && state.craftGoal.runningTask != null) state.craftGoal.pausedBySleep = true;
            if (state.gatherGoal != null && state.gatherGoal.runningTask != null) state.gatherGoal.pausedBySleep = true;
            if (state.inFlight) invalidateInFlight(state);
            if (state.debounce != null) { state.debounce.cancel(); state.debounce = null; }
            state.body.stop();
            state.sleepStarted = now;
            state.sleeping = true;
            manager.setAiChunkLoading(state.id, false);
        }
        return state.sleeping;
    }
    private void tick() {
        ++tick;
        try {
            restores.tick(this::restoreLocation, this::restoreOne);
        } catch (RuntimeException failure) {
            plugin.getLogger().warning("AI 恢复失败，下一轮检查时重试 " + failure);
        }
        if (bots.isEmpty()) {
            if (!restores.hasWork()) updateTicker();
            return;
        }
        if (tick % 600 == 0) { checkpoint(); restorePersistent(); }
        long now = System.currentTimeMillis();
        if (tick % 600 == 0) defeatCooldowns.entrySet().removeIf(entry -> entry.getValue() <= now);
        for (State state : List.copyOf(bots.values())) {
            try {
            Player bot = bot(state);
            if (state.dying || bot == null || !bot.isValid() || bot.isDead()) { discard(state); continue; }
            if (!config.getBoolean("module.enabled", true)) continue;
            if (permissionUsers != null && !permissionUsers.ready(state.id, state.name, now)) continue;
            if (manageIdleLifecycle(state, bot, now)) continue;
            if (state.affinityCombat != null && !state.body.fighting(state.affinityCombat.targetId())) {
                state.affinityCombat = null;
            }
            if (tick % 20 == 0 && state.affinityLoaded) {
                if (state.affinityCombat != null && state.affinity.getOrDefault(state.affinityCombat.targetId(), 50) >= 40) {
                    AiAffinityCombat ended = state.affinityCombat;
                    state.body.stop();
                    state.affinityCombat = null;
                    String event = "AFFINITY_COMBAT_ENDED " + ended.snapshot(state.affinity.getOrDefault(ended.targetId(), 50))
                            + " reason=AFFINITY_RECOVERED";
                    remember(state, event);
                    urgent(state, event);
                }
                if (!defeatCooldownActive(now, defeatCooldowns.getOrDefault(state.memoryKey, 0L))
                        && !"FIGHT".equals(state.body.task()) && !"FLEE".equals(state.body.task()) && !state.body.surfacing()) {
                    Bukkit.getOnlinePlayers().stream().filter(player -> !BotIdentity.isBot(player) && !player.isDead()
                            && player.getWorld().equals(bot.getWorld()) && state.affinity.getOrDefault(player.getUniqueId(), 50) < 40
                            && player.getLocation().distanceSquared(bot.getLocation()) <= 24 * 24
                            && AiPerception.visible(bot.getEyeLocation(), player.getEyeLocation()))
                            .min(Comparator.comparingDouble(player -> player.getLocation().distanceSquared(bot.getLocation())))
                            .ifPresent(player -> {
                                String interrupted = state.body.taskDescription();
                                if (state.body.fight(player.getUniqueId(), false, tick)) {
                                    state.affinityCombat = new AiAffinityCombat(player.getUniqueId(), player.getName(), interrupted);
                                    String event = "AFFINITY_COMBAT_STARTED " + state.affinityCombat.snapshot(
                                            state.affinity.getOrDefault(player.getUniqueId(), 50));
                                    remember(state, event);
                                    urgent(state, event);
                                }
                            });
                }
            }
            AiBody.TaskResult taskResult = state.body.tick(tick);
            if (taskResult != null) {
                if (taskResult.status() == AiBody.TaskStatus.SUCCEEDED || taskResult.status() == AiBody.TaskStatus.PARTIAL) {
                    persistence.goals(state.name,state.goals);
                    persistence.capture(bot, bot.getLocation());
                    persistence.modes(state.name, state.modeAutoEat, state.modeCollectDrops, state.modeSelfDefense, state.modeStay);
                    persistence.save();
                }
                String result = taskResult.outcome();
                rememberUnavailableResource(state, taskResult, now);
                if ("CHOP_WOOD".equals(taskResult.task()) && ("PATH_BLOCKED".equals(result) || "NO_REACHABLE_STAND".equals(result))) {
                    rememberUnavailableTrunk(state, bot, taskResult.resourceKey(), now);
                }
                if ("BREAK_CANCELLED".equals(result) || "BREAK_DENIED".equals(result)) {
                    remember(state, "采集失败：目标方块无法破坏，可能受保护或被插件拒绝；不要反复尝试，寻找其他位置。");
                } else if (result.startsWith("NAVIGATION_") || "PARKOUR_UNAVAILABLE".equals(result)) {
                    remember(state, "路径动作失败：" + result + "。根据材料、保护或地形情况选择其他路线，不要反复尝试同一操作。");
                }
                if (!retryGatherAlternative(state, bot, taskResult, now)) {
                    if (!taskResult.resourceKey().isEmpty()) state.gatherRetries = 0;
                    String event = "TASK_RESULT id=" + taskResult.id() + " task=" + taskResult.task()
                            + " requester=" + taskResult.requester() + " target=" + taskResult.target()
                            + " status=" + taskResult.status() + " outcome=" + result
                            + (taskResult.completedCount() > 0 ? " collected=" + taskResult.completedCount() : "")
                            + (taskResult.detail().isEmpty() ? "" : " furnace_observation=" + taskResult.detail())
                            + (("BREAK_CANCELLED".equals(result) || "BREAK_DENIED".equals(result))
                            ? " detail=方块无法破坏，可能受保护或被插件拒绝；不要反复尝试原方块" : "");
                    remember(state, event);
                    boolean miningResult = state.gatherGoal != null && AiMinePlan.supports(state.gatherGoal.resourceKey)
                            && taskResult.id().equals(state.gatherGoal.runningTask);
                    boolean managed = state.goals.current != null;
                    workResult(state,bot,taskResult);
                    onGatherResult(state, bot, taskResult);
                    onCraftResult(state, bot, taskResult);
                    onGoalResult(state, taskResult);
                    if ("SHELTER_BUILT".equals(result)) {
                        Location at = bot.getLocation();
                        AiMemoryRepository.Landmark shelter = new AiMemoryRepository.Landmark("庇护所", at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
                        queueMemory(() -> { try { if (longTerm.rememberLandmark(state.memoryKey, shelter)) refreshLandmarks(state); } catch (Exception e) { logMemory(e); } });
                    }
                    String key = apiKey(profileFor(state));
                    if (globalDegradedUntil != 0 || state.degradedUntil != 0 || key.isEmpty()) {
                        boolean progress = result.startsWith("CRAFTED_") || result.equals("GATHERED_BLOCK")
                                || result.equals("ARRIVED") || result.equals("CRAFTING_TABLE_PLACED") || result.equals("ATE_FOOD") || result.equals("HUNT_FINISHED") || result.equals("BREATHED");
                        state.nextIdle = Math.min(state.nextIdle, now + (progress ? 5000 : 20000));
                    }
                    if (!managed && !miningResult && !"INTERRUPTED".equals(result) && !"SLEEP_TIMEOUT".equals(result)
                            && !("NO_REACHABLE_STAND".equals(result) && taskResult.requester() == null)
                            && state.goal == null && state.craftGoal == null && state.gatherGoal == null) {
                        if (state.pending.size() >= 10) {
                            int discard = -1;
                            for (int i = 0; i < state.pending.size(); i++) {
                                String pending = state.pending.get(i);
                                if (pending.startsWith("IDLE ") || pending.startsWith("STATE_CHANGE ")) { discard = i; break; }
                            }
                            if (discard >= 0) state.pending.remove(discard);
                        }
                        if (state.pending.size() < 10) {
                            state.pending.add("TASK_EVENT " + event);
                            dispatch(state);
                        }
                    }
                }
            }
            if (tick % 20 == 0 && !state.goals.paused && !state.modeStay && state.goals.current != null
                    && state.goals.current.priority() < 90 && !state.body.inCombat() && !state.body.surfacing()
                    && !state.body.emergency() && !state.body.task().equals("SMELT")) {
                boolean hungry = bot.getFoodLevel() <= 12 && state.modeAutoEat && state.goals.current.kind() != Kind.FOOD;
                boolean full = !AiInventoryCapacity.hasEmptyStorage(bot) && state.goals.place("warehouse",bot) != null;
                if (hungry && state.goals.cooldown.getOrDefault("FOOD/food",0L) <= now || full && state.goals.cooldown.getOrDefault("STORE/warehouse",0L) <= now) {
                    interruptWork(state);
                    state.goals.current = hungry ? new Job(Kind.FOOD,"food",8,null,"补给",96)
                            : new Job(Kind.STORE,"warehouse",0,null,"整理",92);
                }
            }
            if (tick % 10 == 0) runWork(state,bot,now);
            if (!state.goals.paused && state.gatherGoal != null && "IDLE".equals(state.body.task())) stepGatherGoal(state, bot);
            if (!state.goals.paused && state.craftGoal != null && "IDLE".equals(state.body.task())) stepCraftGoal(state, bot);
            if (state.goal != null && state.craftGoal == null && state.gatherGoal == null && "IDLE".equals(state.body.task())) {
                advanceGoal(state);
            }
            if (state.goal == null && state.craftGoal == null && state.gatherGoal == null
                    && !state.pending.isEmpty() && !state.inFlight && state.debounce == null) {
                dispatch(state);
            }
            if (tick % 20 == 0) {
                boolean night = bot.getWorld().getTime() >= 12000;
                boolean storm = bot.getWorld().hasStorm();
                boolean full = !AiInventoryCapacity.hasEmptyStorage(bot);
                if (state.wasNight != null && state.wasNight != night) stateChange(state, night ? "NIGHT" : "DAY", now);
                if (state.wasStorm != null && state.wasStorm != storm) stateChange(state, storm ? "RAIN_STARTED" : "RAIN_STOPPED", now);
                if (state.inventoryFull != null && state.inventoryFull != full && full) stateChange(state, "INVENTORY_FULL", now);
                state.wasNight = night; state.wasStorm = storm; state.inventoryFull = full;
                var maxHealth = bot.getAttribute(Attribute.MAX_HEALTH);
                boolean low = maxHealth != null && bot.getHealth() <= maxHealth.getValue() * .25;
                boolean falling = bot.getFallDistance() > 4;
                if ((low && !state.lowHealth || falling && !state.falling) && now - state.lastDanger >= 1500) {
                    state.lastDanger = now;
                    if (low && bot.getFoodLevel() < 20 && !state.body.inCombat() && AiBody.hasFood(bot)) state.body.eat(tick);
                    urgent(state, "DANGER " + (low ? "LOW_HEALTH " : "") + (falling ? "FALLING" : ""));
                }
                state.lowHealth = low; state.falling = falling;
                String healthKey = apiKey();
                boolean readyToRecover = (globalDegradedUntil != 0 && now >= globalDegradedUntil)
                        || (state.degradedUntil != 0 && now >= state.degradedUntil);
                if (!healthKey.isEmpty() && readyToRecover
                        && !healthProbeInFlight && !state.inFlight && state.pending.isEmpty() && state.debounce == null) {
                    state.pending.add("HEALTH_CHECK"); dispatch(state);
                }
                // Breathing is controlled locally even during an in-flight model request.
                org.bukkit.Material eyeBlock = bot.getEyeLocation().getBlock().getType();
                boolean submerged = eyeBlock == org.bukkit.Material.WATER || eyeBlock == org.bukkit.Material.BUBBLE_COLUMN;
                if (submerged && bot.getRemainingAir() < 80 && !state.body.surfacing()) {
                    state.body.surface(tick);
                    state.lastDanger = now; urgent(state, "DANGER LOW_AIR");
                }
                // Survival reflexes remain active without discarding long-term goals.
                if (state.modeAutoEat && bot.getFoodLevel() <= 12 && state.body.idle() && now >= state.nextEat && AiBody.hasFood(bot)) {
                    state.nextEat = now + 20000;
                    state.body.eat(tick);
                }
                if (state.modeCollectDrops && !state.modeStay && !state.goals.paused && state.goals.current == null && tick % 20 == 0 && state.body.idle()
                        && state.craftGoal == null && state.gatherGoal == null && state.goal == null) {
                    state.body.collectNearbyDrop(tick);
                }
                if ((bot.getFireTicks() > 0 || bot.getLocation().getBlock().isLiquid() && bot.getLocation().getBlock().getType().name().contains("LAVA"))
                        && now - state.lastDanger >= 1500) {
                    state.lastDanger = now; state.body.escapeHazard(tick); urgent(state, "DANGER environmental hazard");
                }
                if (!state.body.inCombat() && !state.body.emergency() && now >= state.nextScan) {
                    state.nextScan = now + ThreadLocalRandom.current().nextLong(3000, 6001);
                    localAttention(state, bot, now);
                }
                if (!config.getBoolean("autonomy.enabled",true) && state.body.idle() && !scriptActive(state) && now >= state.nextIdle) {
                    state.nextIdle = nextIdleDeadline(now);
                    if (state.pending.size() < 10) state.pending.add("IDLE decide next goal");

                    dispatch(state);
                }
            }
            } catch (RuntimeException | LinkageError failure) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "AI 玩家本地行为失败，已停止当前动作", failure);
                try { state.body.stop(); } catch (RuntimeException ignored) { }
                if (state.goals.current != null) {
                    state.craftGoal = null;
                    state.gatherGoal = null;
                    state.goals.finish("SCRIPT_ERROR", now);
                }
                state.degradedUntil = now + 60000;
                ++state.generation;
            }
        }
    }
    private void localAttention(State state, Player bot, long now) {
        AiPerception.Snapshot visible = AiPerception.capture(bot, state.body.task(), Math.min(10, config.getDouble("event-engine.perception-radius", 24)), false);
        if (state.modeSelfDefense) {
            for (AiPerception.Seen seen : visible.entities()) {
                Entity entity = Bukkit.getEntity(UUID.fromString(seen.id()));
                if (entity instanceof Monster monster && seen.distance() <= 8) {
                    state.body.fight(monster.getUniqueId(), lowHealth(bot, 0), tick);
                    if (now - state.lastDanger >= 1500) { state.lastDanger = now; urgent(state, "DANGER visible hostile " + seen.kind()); }
                    return;
                }
            }
        }
        if (!state.body.idle()) return;
        List<AiPerception.Seen> targets = visible.entities().stream().filter(e -> e.distance() <= 10).toList();
        if (!targets.isEmpty()) {
            AiPerception.Seen seen = targets.get(ThreadLocalRandom.current().nextInt(targets.size()));
            Entity entity = Bukkit.getEntity(UUID.fromString(seen.id()));
            if (entity instanceof LivingEntity living) state.body.look(living.getEyeLocation());
            else if (entity instanceof Item item) state.body.look(item.getLocation().add(0, .15, 0));
        }
    }
    private void saveGoals(State state) {
        persistence.goals(state.name, state.goals);
        Player player = bot(state);
        if (player != null && player.isValid() && !state.dying) persistence.capture(player, player.getLocation());
        persistence.save();
    }

    private void interruptWork(State state) {
        var goals = state.goals;
        state.gatherGoal = null;
        state.craftGoal = null;
        state.goal = null;
        if (!state.body.inCombat() && !state.body.surfacing() && !state.body.emergency()) state.body.cancel();
        goals.suspend();
    }

    private void finishWork(State state, String failure) {
        var goals = state.goals;
        var job = goals.current;
        if (job == null) return;
        goals.finish(failure, System.currentTimeMillis());
        state.lastBlocker = failure;
        remember(state, "GOAL_RESULT " + goals.last);
        if (job.deliver() && failure == null) {
            goals.current = new Job(Kind.DELIVER,AiMiningOrder.drop(job.key()).name(),job.requested(),job.owner(),job.source(),85);
            saveGoals(state);
            return;
        }
        if (job.order()) {
            plugin.getLogger().info(state.name + " " + (job.kind() == Kind.GATHER
                    ? (failure == null ? "GATHER_VERIFIED " : "GATHER_FAILED ") : "") + goals.last);
            Player sender = job.owner() == null ? null : Bukkit.getPlayer(job.owner());
            if (sender != null) sender.sendMessage(state.name + "：" + job.label() + " "
                    + (failure == null ? (job.kind() == Kind.DELIVER ? "已向你抛出物品，请拾取。" : "完成") : AiMiningOrder.failure(failure)));
        }
        saveGoals(state);
    }

    private void submit(State state, Player bot, Job job) {
        var goals = state.goals;
        if (goals.paused || state.modeStay || state.goal != null) throw new ActionUnavailable("PAUSED_OR_STAY");
        if (goals.current != null && (goals.current.order() || goals.current.priority() >= 90 || "SMELT".equals(state.body.task()))) {
            if (!goals.offer(job)) throw new ActionUnavailable("DUPLICATE_OR_FULL");
            saveGoals(state);
            return;
        }
        if (goals.current != null) interruptWork(state);
        else if (!state.body.inCombat() && !state.body.surfacing() && !state.body.emergency()) state.body.cancel();
        goals.current = job;
        goals.next = 0;
        saveGoals(state);
        if ("IDLE".equals(state.body.task())) runWork(state,bot,System.currentTimeMillis());
    }

    private void craftFor(State state, Player bot, Material item, int amount, boolean prerequisite) {
        var g = state.goals;
        g.prerequisite = prerequisite;
        state.craftGoal = new CraftGoal(item, amount, AiGoalManager.count(bot,item), g.current.owner(), g.current.source());
        if (!prerequisite) g.attach(state.craftGoal.resources);
        stepCraftGoal(state,bot);
    }

    private void gatherFor(State state, Player bot, String resource, int amount, boolean prerequisite) {
        var g = state.goals;
        g.prerequisite = prerequisite;
        var goal = new GatherGoal(resource, amount, AiResourceHelper.countResourceInInventory(bot,resource),
                g.current.owner(),g.current.source());
        if (!prerequisite) g.attach(goal.resources);
        state.gatherGoal = goal;
        stepGatherGoal(state,bot);
    }

    private void runWork(State state, Player bot, long now) {
        var g = state.goals;
        if (!config.getBoolean("autonomy.enabled",true) && g.current != null && !g.current.order()
                && g.current.kind() != Kind.RECOVER && g.current.priority() < 90) {
            interruptWork(state);
            g.cancelFirst();
        }
        if (g.paused || state.modeStay || state.goal != null || state.craftGoal != null || state.gatherGoal != null
                || g.action != null || !state.body.idle() || now < g.next) return;
        if (g.current == null) {
            if ((state.inFlight || !state.pendingSocial.isEmpty()) && g.queue.stream().noneMatch(Job::order)) return;
            if (!config.getBoolean("autonomy.enabled",true)) g.queue.removeIf(job -> !job.order());
            boolean full = !AiInventoryCapacity.hasEmptyStorage(bot) || java.util.Arrays.stream(
                    bot.getInventory().getStorageContents()).filter(java.util.Objects::isNull).count() <= 2;
            if (config.getBoolean("autonomy.enabled",true) && config.getBoolean("autonomy.cooperation",true)
                    && g.cooldown.getOrDefault("ASSIST/share",0L) <= now && g.weight(config,bot,"social",55)>0) {
                for (State peer : bots.values()) {
                    if (peer == state || peer.sleeping || peer.dying || peer.modeStay || peer.goals.paused) continue;
                    Player other = bot(peer);
                    if (other != null && other.getWorld().equals(bot.getWorld()) && other.getLocation().distanceSquared(bot.getLocation()) <= 144
                            && AiGoalScripts.share(bot,other) != null) {
                        g.offer(new Job(Kind.ASSIST,"share",0,null,peer.name,g.weight(config,bot,"social",55)));
                        break;
                    }
                }
            }
            g.select(bot,config,now,bot.getWorld().getTime() >= 12000,full);
            if (g.current == null) return;
            saveGoals(state);
        }
        Job job = g.current;
        g.next = now + 500;
        if (++g.attempts > 64) { finishWork(state,"STEP_LIMIT"); return; }
        int tier = AiGoalManager.tier(bot,false);
        int need = job.kind() == Kind.DELIVER ? 0 : AiGoalManager.required(job.key());
        if (job.kind() == Kind.FOOD && bot.getFoodLevel() > 12 && AiGoalManager.foodStock(bot) >= job.target()) {
            finishWork(state,null);
            return;
        }
        if (job.kind() == Kind.GATHER && AiResourceHelper.countResourceInInventory(bot,job.key()) >= job.target()
                || job.kind() == Kind.CRAFT && AiGoalManager.count(bot,Material.valueOf(job.key())) >= job.target()) {
            finishWork(state,null);
            return;
        }
        // Stock stone for a furnace before descending for iron. Avoid repeated surface trips.
        if (tier == 2 && need >= 2 && !bot.getInventory().contains(Material.FURNACE)
                && AiGoalManager.count(bot,Material.IRON_INGOT) < 3
                && AiGoalManager.count(bot,Material.COBBLESTONE) < 8
                && AiFacilities.findNearestFurnace(bot.getLocation(),16) == null) {
            int missing = 8-AiGoalManager.count(bot,Material.COBBLESTONE);
            Location warehouse = g.place("warehouse",bot);
            if (!g.withdrew && warehouse != null && warehouse.distanceSquared(bot.getLocation()) <= 144
                    && AiGoalScripts.owned(bot,warehouse) && AiBlockAccess.inventory(warehouse.getBlock()).contains(Material.COBBLESTONE)) {
                g.withdrew = true;
                state.body.interactContainer(false,Material.COBBLESTONE,missing,warehouse,tick);
                g.action = state.body.taskId();
                return;
            }
            gatherFor(state,bot,"STONE",missing,true);
            return;
        }
        if (tier < need) {
            craftFor(state,bot,AiGoalManager.pick(tier+1),1,true);
            return;
        }
        if (job.kind() == Kind.GATHER && AiMinePlan.supports(job.key()) && tier > 0
                && AiGoalManager.tier(bot,true) < need && !g.spare) {
            g.spare = true;
            craftFor(state,bot,AiGoalManager.pick(need),1,true);
            return;
        }
        Location home = g.place("home",bot);
        switch (job.kind()) {
            case GATHER -> {
                if ((AiMinePlan.supports(job.key()) || "LOG".equals(job.key())) && !g.returning) {
                    g.returning = true;
                    Location shaft = g.place("LOG".equals(job.key()) ? "forest" : "mine",bot);
                    if (shaft != null && shaft.isChunkLoaded() && shaft.distanceSquared(bot.getLocation()) > 36
                            && shaft.distanceSquared(bot.getLocation()) <= 4096 && BotNavigator.canStand(shaft)) {
                        state.body.move(shaft,tick);
                        break;
                    }
                }
                gatherFor(state,bot,job.key(),job.target()-AiResourceHelper.countResourceInInventory(bot,job.key()),false);
                return;
            }
            case CRAFT -> {
                Material item = Material.valueOf(job.key());
                craftFor(state,bot,item,job.target()-AiGoalManager.count(bot,item),false);
                return;
            }
            case EQUIP -> {
                Material piece = Material.valueOf(job.key());
                if (!bot.getInventory().contains(piece)) {
                    craftFor(state,bot,piece,1,true);
                    return;
                }
                state.body.equipBestGear();
                boolean worn = java.util.Arrays.stream(bot.getInventory().getArmorContents())
                        .anyMatch(item -> item != null && item.getType() == piece);
                finishWork(state,worn ? null : "EQUIP_FAILED");
                return;
            }
            case RECOVER -> {
                state.body.equipBestGear();
                if (home == null || home.distanceSquared(bot.getLocation()) < 9) { finishWork(state,null); return; }
                state.body.move(home,tick);
            }
            case HOME -> {
                if (home == null) { finishWork(state,"NO_HOME"); return; }
                state.body.move(home,tick);
            }
            case SHELTER -> {
                int missing = 23 - AiGoalScripts.supplies(bot);
                if (missing > 0) {
                    gatherFor(state,bot,"DIRT",missing,true);
                    return;
                }
                String error = state.body.buildShelter(tick);
                if (error != null) { finishWork(state,error); return; }
            }
            case STORE -> {
                if (home == null) { finishWork(state,"NO_HOME"); return; }
                if (home.distanceSquared(bot.getLocation()) > 9) {
                    state.body.move(home,tick);
                    break;
                }
                Location chest = g.place("warehouse",bot);
                if (chest == null) {
                    if (!bot.getInventory().contains(Material.CHEST)) {
                        craftFor(state,bot,Material.CHEST,1,true);
                        return;
                    }
                    chest = state.body.placeStorage();
                    if (!AiGoalScripts.registerChest(bot,chest)) { finishWork(state,"CHEST_PLACEMENT_FAILED"); return; }
                    g.mark("warehouse",chest);
                }
                if (!AiGoalScripts.owned(bot,chest)) {
                    g.places.remove("warehouse");
                    finishWork(state,"CHEST_CHANGED");
                    return;
                }
                Material extra = AiGoalScripts.surplus(bot);
                if (extra == null) { finishWork(state,null); return; }
                state.body.interactContainer(true,extra,Math.min(64,AiGoalManager.count(bot,extra)-16),chest,tick);
            }
            case SLEEP -> state.body.sleepInBed(null,tick);
            case FOOD -> {
                if (bot.getFoodLevel() <= 12 && AiBody.hasFood(bot) && state.modeAutoEat) state.body.eat(tick);
                else if (AiGoalManager.count(bot,Material.WHEAT) >= 3) {
                    craftFor(state,bot,Material.BREAD,1,true);
                    return;
                } else if (!AiGoalScripts.cook(bot,state.body,tick)
                        && !AiGoalScripts.findFood(bot,state.body,tick,config.getBoolean("autonomy.hunt",false))) {
                    finishWork(state,"FOOD_UNAVAILABLE"); return;
                }
            }
            case EXPLORE -> {
                if (!AiGoalScripts.explore(bot,state.body,tick)) { finishWork(state,"NO_SAFE_ROUTE"); return; }
            }
            case FARM -> { finishWork(state,state.body.plantWheat() ? null : "NO_FARMLAND"); return; }
            case DELIVER -> {
                Player recipient = job.owner() == null ? null : Bukkit.getPlayer(job.owner());
                if (recipient == null || !recipient.getWorld().equals(bot.getWorld())) {
                    finishWork(state,"RECIPIENT_UNAVAILABLE"); return;
                }
                Material item = Material.valueOf(job.key());
                if (AiGoalManager.count(bot,item) < job.target()) { finishWork(state,"DELIVERY_STOCK_CHANGED"); return; }
                state.body.giveItem(job.owner(),item,job.target(),tick);
            }
            case ASSIST -> {
                State peer = bots.values().stream().filter(other -> other.name.equalsIgnoreCase(job.source())).findFirst().orElse(null);
                Player recipient = peer == null ? null : bot(peer);
                if (recipient == null || !recipient.getWorld().equals(bot.getWorld()) || recipient == bot) {
                    finishWork(state,"PEER_UNAVAILABLE"); return;
                }
                Material item = AiGoalScripts.share(bot,recipient);
                if (item == null) { finishWork(state,"NO_SURPLUS"); return; }
                state.body.giveItem(peer.id,item,item.name().endsWith("_PICKAXE") ? 1 : 2,tick);
            }
        }
        g.action = state.body.taskId();
        if (g.action == null) finishWork(state,"ACTION_NOT_STARTED");
    }

    private void workResult(State state, Player bot, AiBody.TaskResult result) {
        var g = state.goals;
        if ("SHELTER_BUILT".equals(result.outcome())) g.mark("home",bot.getLocation());
        if ("CRAFTING_TABLE_PLACED".equals(result.outcome()) && state.body.lastPlacedTable() != null)
            g.mark("table",state.body.lastPlacedTable());
        if ("SMELT".equals(result.task())) {
            var furnace = AiFacilities.findNearestFurnace(bot.getLocation(),6);
            if (furnace != null) g.mark("furnace",furnace.getLocation());
        }
        if ("TUNNEL".equals(result.task()) && result.status() == AiBody.TaskStatus.SUCCEEDED)
            g.mark("mine",bot.getLocation());
        if ("CHOP_WOOD".equals(result.task()) && result.status() == AiBody.TaskStatus.SUCCEEDED)
            g.mark("forest",bot.getLocation());
        if (g.current == null || g.action == null || !g.action.equals(result.id())) return;
        g.action = null;
        if (result.status() == AiBody.TaskStatus.INTERRUPTED && ++g.retries <= 3) return;
        if (result.status() != AiBody.TaskStatus.SUCCEEDED) { finishWork(state,result.outcome()); return; }
        if (result.outcome().startsWith("WITHDREW_")) return;
        if (g.current.kind() == Kind.DELIVER && !result.outcome().equals("GAVE_"+g.current.target()+"_"+g.current.key())) {
            finishWork(state,"DELIVERY_PARTIAL");
            return;
        }
        if (g.current.kind() == Kind.FOOD && !"ATE_FOOD".equals(result.outcome())) {
            if (!"COLLECT_DROP".equals(result.task()) && state.body.collectNearbyDrop(tick)) { g.action = state.body.taskId(); return; }
            if (AiBody.hasFood(bot) && state.modeAutoEat && bot.getFoodLevel() <= 12) {
                state.body.eat(tick);
                g.action = state.body.taskId();
                return;
            }
            if (AiGoalManager.foodStock(bot) < g.current.target()) {
                if (g.attempts < 3) return;
                finishWork(state,"FOOD_RESERVE_LOW");
                return;
            }
        }
        if ("MOVE".equals(result.task()) && (g.current.kind() == Kind.STORE || g.current.kind() == Kind.GATHER)) return;
        finishWork(state,null);
    }

    private static boolean lowHealth(Player bot, double incomingDamage) {
        var max = bot.getAttribute(Attribute.MAX_HEALTH);
        return max != null && bot.getHealth() - Math.max(0, incomingDamage) <= max.getValue() * .25;
    }
    private long nextIdleDeadline(long now) {
        List<Integer> range = config.getIntegerList("event-engine.idle-heartbeat-range-sec");
        int min = range.size() >= 2 ? Math.max(10, Math.min(600, range.get(0))) : 45;
        int max = range.size() >= 2 ? Math.max(min, Math.min(600, range.get(1))) : 90;
        return now + ThreadLocalRandom.current().nextLong(min * 1000L, max * 1000L + 1);
    }
    private static final class ActionUnavailable extends RuntimeException {
        ActionUnavailable(String reason) { super(reason); }
    }
    private void execute(State state, AiIntent intent, UUID requestSpeaker, String requestSpeakerName) {
        Player bot = bot(state);
        if (bot == null || !bot.isValid()) return;
        JsonObject args = intent.arguments();
        if (state.body.surfacing() && AiToolSchemas.SURFACING_BLOCKED_TOOLS.contains(intent.name())) {
            throw new ActionUnavailable("SURFACING_IN_PROGRESS");
        }
        switch (intent.name()) {
            case "chat_reply" -> {
                List<String> validated = extractChatMessages(args);
                if (validated.isEmpty()) break;
                validated = splitLongReplies(validated);
                Player speaker = requestSpeaker == null ? null : Bukkit.getPlayer(requestSpeaker);
                if (state.body.idle() && speaker != null && speaker.getWorld().equals(bot.getWorld())
                        && AiPerception.visible(bot.getEyeLocation(), speaker.getEyeLocation())) state.body.look(speaker.getEyeLocation());
                long delay = 0;
                int baseThink = Math.max(0, Math.min(10000, config.getInt("persona.base-think-delay-ms", 1000)));
                int typing = Math.max(0, Math.min(500, config.getInt("persona.typing-speed-ms-per-char", 110)));
                long replyGeneration = ++state.chatGeneration;
                String impression = optionalImpression(args);
                int affinityDelta = optionalAffinity(args);
                boolean first = true;
                for (String line : validated) {
                    boolean firstPart = first; first = false;
                    long think = baseThink == 0 ? 0 : ThreadLocalRandom.current().nextLong(Math.max(0, baseThink - 200), baseThink + 201L);
                    long perChar = typing == 0 ? 0 : ThreadLocalRandom.current().nextLong(Math.max(0, typing - 10), typing + 11L);
                    delay += Math.max(1, (think + line.codePointCount(0, line.length()) * perChar + ThreadLocalRandom.current().nextLong(0, 301)) / 50);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        Player current = bot(state);
                        if (!closed && bots.get(state.id) == state && state.chatGeneration == replyGeneration && config.getBoolean("module.enabled", true) && current != null && current.isValid()) {
                            long now = System.currentTimeMillis();
                            state.outboundChats.removeIf(entry -> now - entry.createdAt() > 30000);
                            while (state.outboundChats.size() >= 16) state.outboundChats.pollFirst();
                            PendingChat pendingChat = new PendingChat(replyGeneration, requestSpeaker, requestSpeakerName, impression, affinityDelta, firstPart, now);
                            state.outboundChats.addLast(pendingChat);
                            try { state.body.sendChat(line); }
                            catch (RuntimeException failure) {
                                state.outboundChats.remove(pendingChat);
                                plugin.getLogger().warning("AI 玩家聊天发送失败: " + failure.getClass().getSimpleName());
                            }
                        }
                    }, delay);
                    delay += ThreadLocalRandom.current().nextLong(20, 41);
                }
                state.body.typing(requestSpeaker, tick + delay);
            }
            case "cancel_task" -> {
                if (state.body.surfacing()) throw new ActionUnavailable("CANNOT_CANCEL_EMERGENCY_ACTION");
                if (state.goals.current != null) {
                    interruptWork(state);
                    state.goals.cancelFirst();
                    saveGoals(state);
                    break;
                }
                if ("IDLE".equals(state.body.task()) && state.goal == null && state.craftGoal == null && state.gatherGoal == null) break;
                state.goal = null;
                state.craftGoal = null;
                state.gatherGoal = null;
                state.lastBlocker = null;
                state.body.cancel();
            }
            case "set_goal" -> setGoal(state, args, requestSpeaker, requestSpeakerName);
            case "craft_goal" -> {
                String item = strField(args, "item", "");
                Material target = AiDependencyPlanner.matchMaterialOrAlias(item);
                if (target == null || target.isAir()) throw new IllegalArgumentException("item");
                int count = intField(args, "count", 1, 1, 64);
                if (!state.executingGoalStep) {
                    submit(state,bot,new Job(Kind.CRAFT,target.name(),AiGoalManager.count(bot,target)+count,
                            requestSpeaker,requestSpeakerName,85,count,false));
                    break;
                }
                state.gatherGoal = null;
                state.lastBlocker = null;
                int baseline = AiResourceHelper.countMaterialInInventory(bot, target);
                state.craftGoal = new CraftGoal(target, count, baseline, requestSpeaker, requestSpeakerName);
                remember(state, "CRAFT_GOAL_STARTED item=" + target.name() + " count=" + count);
                stepCraftGoal(state, bot);
            }
            case "descend_pillar" -> {
                if (state.modeStay || !config.getBoolean("behavior.pillar-descent.enabled", true))
                    throw new ActionUnavailable("PILLAR_DISABLED_OR_STAY");
                state.body.descend(tick);
            }
            case "dig_tunnel" -> {
                if (!miningEnabled(state)) throw new ActionUnavailable("TUNNEL_DISABLED_OR_STAY");
                int length = intField(args, "length", 8, 1, miningLimit());
                state.body.tunnel(new AiMinePlan(bot, "STAIRS", length, state.unavailableResources), tick);
            }
            case "gather_resource" -> {
                String res = strField(args, "resource", "");
                if (res.isBlank()) throw new IllegalArgumentException("resource");
                String normalized = AiResourceHelper.normalizeResourceKey(res);
                int count = intField(args, "count", 4, 1, 64);
                if (!state.executingGoalStep) {
                    submit(state,bot,new Job(Kind.GATHER,normalized,AiResourceHelper.countResourceInInventory(bot,normalized)+count,
                            requestSpeaker,requestSpeakerName,85,count,false));
                    break;
                }
                state.craftGoal = null;
                state.lastBlocker = null;
                int baseline = AiResourceHelper.countResourceInInventory(bot, normalized);
                state.gatherGoal = new GatherGoal(normalized, count, baseline, requestSpeaker, requestSpeakerName);
                remember(state, "GATHER_GOAL_STARTED resource=" + normalized + " count=" + count);
                stepGatherGoal(state, bot);
            }
            case "smelt_item" -> {
                String rawItem = strField(args, "item", "");
                Material requested = AiItemPolicy.requireItem(rawItem);
                int count = intField(args, "count", 1, 1, 64);
                Material input = state.body.pendingInput(requested, count, tick);
                if (input == null) input = AiDependencyPlanner.findAvailableSmeltInput(bot.getInventory(), requested);
                if (input == null) input = requested;
                String rawFuel = strField(args, "fuel", "");
                Material fuel = rawFuel.isEmpty() ? null : AiItemPolicy.requireItem(rawFuel);
                if (fuel != null && !fuel.isFuel()) throw new IllegalArgumentException("fuel");
                state.body.smelt(input, fuel, count, null, tick);
                extendTaskDeadline(state);
            }
            case "inspect_furnace" -> {
                String identifier = strField(args, "identifier", "");
                org.bukkit.block.Block furnace;
                if (identifier.isEmpty()) furnace = AiFacilities.findNearestFurnace(bot.getLocation(), 5);
                else {
                    AiPerception.BlockSeen seen = findBlock(state, identifier).orElseThrow(() -> new ActionUnavailable("BLOCK_NOT_FOUND"));
                    if (!seen.visible() || !bot.getWorld().isChunkLoaded(seen.x() >> 4, seen.z() >> 4)) throw new ActionUnavailable("BLOCK_NOT_VISIBLE");
                    furnace = bot.getWorld().getBlockAt(seen.x(), seen.y(), seen.z());
                    if (!furnace.getType().name().equals(seen.material())) throw new ActionUnavailable("TARGET_CHANGED");
                }
                if (furnace == null) throw new ActionUnavailable("NO_FURNACE_NEARBY");
                if (bot.getEyeLocation().distanceSquared(furnace.getLocation().add(.5, .5, .5)) > 20.25
                        || !AiPerception.inForwardHemisphere(bot.getEyeLocation(), furnace.getLocation().add(.5, .5, .5))
                        || !AiPerception.visibleBlockAnyFace(bot.getEyeLocation(), furnace)) throw new ActionUnavailable("FURNACE_OUT_OF_REACH_OR_NOT_VISIBLE");
                String observed = AiWorldActions.inspectFurnace(bot, furnace);
                if (!observed.startsWith("FURNACE_INSPECTION|")) throw new ActionUnavailable(observed);
                String event = "FURNACE_OBSERVATION " + observed.substring("FURNACE_INSPECTION|".length());
                remember(state, event);
                notifySkillOutcome(state, event);
            }
            case "container_action" -> {
                var transfer = AiItemPolicy.Transfer.from(args);
                var container = AiFacilities.findNearestContainer(bot.getLocation(), 16);
                if (container == null) throw new ActionUnavailable("NO_CONTAINER_NEARBY");
                state.body.interactContainer(transfer.deposit(), transfer.filter(), transfer.count(), container.getLocation().add(0.5, 0.5, 0.5), tick);
            }
            case "sleep_in_bed" -> {
                var bed = AiFacilities.findNearestBed(bot.getLocation(), 16);
                Material invBed = AiWorldActions.findBedInInventory(bot.getInventory());
                if (bed == null && invBed == null) throw new ActionUnavailable("NO_BED_NEARBY_OR_IN_INVENTORY");
                state.body.sleepInBed(bed != null ? bed.getLocation().add(0.5, 0.5, 0.5) : null, tick);
            }
            case "give_item" -> {
                String targetPlayerName = strField(args, "player", "");
                boolean dropHere = boolField(args, "drop_here", false);
                Player recipient = dropHere ? null : resolveRecipientPlayer(bot, requestSpeaker, requestSpeakerName, targetPlayerName);
                if (!dropHere && recipient == null) throw new ActionUnavailable("RECIPIENT_NOT_FOUND");
                String rawItem = strField(args, "item", "");
                Material itemMat = AiDependencyPlanner.matchMaterialOrAlias(rawItem);
                if (itemMat == null || itemMat.isAir()) throw new IllegalArgumentException("item");
                int count = intField(args, "count", 1, 1, 64);
                if (AiResourceHelper.countMaterialInInventory(bot, itemMat) <= 0) {
                    throw new ActionUnavailable("NO_" + itemMat.name() + "_IN_INVENTORY");
                }
                if (dropHere) dropItem(bot, itemMat.name(), count);
                else state.body.giveItem(recipient.getUniqueId(), itemMat, count, tick);
            }
            case "equip_best_gear" -> {
                String equipped = state.body.equipBestGear();
                remember(state, equipped);
            }
            case "set_mode" -> {
                String mode = strField(args, "mode", "").toLowerCase(Locale.ROOT);
                boolean enabled = boolField(args, "enabled", true);
                switch (mode) {
                    case "auto_eat" -> state.modeAutoEat = enabled;
                    case "collect_drops" -> state.modeCollectDrops = enabled;
                    case "self_defense" -> state.modeSelfDefense = enabled;
                    case "stay" -> {
                        if (enabled && state.goals.current != null) interruptWork(state);
                        state.modeStay = enabled;
                        configureDescent(state);
                        if (enabled && ("MOVE".equals(state.body.task()) || "TUNNEL".equals(state.body.task()))) state.body.stop();
                    }
                    default -> throw new IllegalArgumentException("mode");
                }
                persistence.modes(state.name, state.modeAutoEat, state.modeCollectDrops, state.modeSelfDefense, state.modeStay);
                persistence.save();
                remember(state, "MODE_UPDATED " + mode + "=" + enabled);
            }
            case "organize_inventory" -> {
                int freed = AiInventoryCapacity.compact(bot);
                if (freed < 0) throw new ActionUnavailable("INVENTORY_CHANGED");
                remember(state, "INVENTORY_ORGANIZED freed_slots=" + freed);
            }
            case "turn" -> {
                double yawDelta = finiteAngle(args, "yaw_delta");
                double pitchDelta = finiteAngle(args, "pitch_delta");
                state.body.turn((float) yawDelta, (float) pitchDelta);
                Location facing = bot.getLocation();
                String event = "TURN_COMPLETED yaw=" + facing.getYaw() + " pitch=" + facing.getPitch() + "；已更新朝向，请根据新的可见方块继续。";
                remember(state, event);
                notifySkillOutcome(state, event);
            }
            case "move_to_target" -> {
                String identifier = strField(args, "identifier", "");
                if (identifier.isEmpty()) throw new IllegalArgumentException("identifier");
                String type = strField(args, "target_type", "").toUpperCase(Locale.ROOT);
                if (type.isEmpty()) type = inferMoveTargetType(state, identifier);
                if ("COORDS".equals(type) && !config.getBoolean("privacy.send-coordinates", false))
                    throw new ActionUnavailable("COORDINATES_DISABLED");
                boolean sprint = boolField(args, "sprint", false);
                if ("PLAYER".equals(type)) {
                    LivingEntity living = findLivingTarget(state, bot, identifier);
                    if (boolField(args, "follow", false)) state.body.follow(living, tick, sprint);
                    else state.body.move(living.getLocation(), tick, sprint);
                } else if ("BLOCK".equals(type)) {
                    AiPerception.BlockSeen block = findBlock(state, identifier)
                            .orElseThrow(() -> new ActionUnavailable("BLOCK_NOT_FOUND"));
                    if (!bot.getWorld().isChunkLoaded(block.x() >> 4, block.z() >> 4)) throw new ActionUnavailable("TARGET_UNLOADED");
                    state.body.move(new Location(bot.getWorld(), block.x() + .5, block.y(), block.z() + .5), tick, sprint);
                } else if ("LANDMARK".equals(type) || "COORDS".equals(type)) {
                    Location destination = "LANDMARK".equals(type)
                            ? landmarkDestination(state, bot, identifier) : coordinateDestination(state, bot, identifier);
                    if (destination.distanceSquared(bot.getLocation()) > 512 * 512 || !bot.getWorld().getWorldBorder().isInside(destination)) throw new ActionUnavailable("LANDMARK_UNREACHABLE");
                    state.body.move(destination, tick, sprint);
                } else throw new IllegalArgumentException("target type");
            }
            case "remember_landmark" -> {
                String label = landmarkLabel(args);
                Location at = bot.getLocation();
                AiMemoryRepository.Landmark landmark = new AiMemoryRepository.Landmark(label, at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
                if (!queueMemory(() -> {
                    try {
                        boolean saved = longTerm.rememberLandmark(state.memoryKey, landmark);
                        refreshLandmarks(state);
                        memoryResult(state, saved ? "LANDMARK_SAVED" : "LANDMARK_LIMIT_REACHED");
                    } catch (Exception e) { logMemory(e); memoryResult(state, "MEMORY_ERROR"); }
                })) throw new ActionUnavailable("MEMORY_QUEUE_FULL");
            }
            case "forget_landmark" -> {
                String label = landmarkLabel(args);
                if (!queueMemory(() -> {
                    try {
                        boolean removed = longTerm.forgetLandmark(state.memoryKey, label);
                        refreshLandmarks(state);
                        memoryResult(state, removed ? "LANDMARK_FORGOTTEN" : "UNKNOWN_LANDMARK");
                    } catch (Exception e) { logMemory(e); memoryResult(state, "MEMORY_ERROR"); }
                })) throw new ActionUnavailable("MEMORY_QUEUE_FULL");
            }
            case "build_shelter" -> {
                String failure = state.body.buildShelter(tick);
                if (failure != null) throw new ActionUnavailable(failure);
            }
            case "interact_block" -> {
                String identifier = strField(args, "identifier", "");
                AiPerception.BlockSeen seen = findBlock(state, identifier)
                        .orElseThrow(() -> new ActionUnavailable("BLOCK_NOT_FOUND"));
                if (!seen.visible() || !bot.getWorld().isChunkLoaded(seen.x() >> 4, seen.z() >> 4)) throw new ActionUnavailable("BLOCK_NOT_VISIBLE");
                var block = bot.getWorld().getBlockAt(seen.x(), seen.y(), seen.z());
                if (!block.getType().name().equals(seen.material()) || !AiBlockAccess.reachable(bot.getEyeLocation(), block)) throw new ActionUnavailable("BLOCK_OUT_OF_REACH");
                String result = AiWorldActions.interactSwitch(plugin, bot, block);
                if (result != null) throw new ActionUnavailable(result);
            }
            case "combat_response" -> {
                String stance = strField(args, "stance", "").toUpperCase(Locale.ROOT);
                if (!"FIGHT".equals(stance) && !"FLEE".equals(stance) && !"SHIELD".equals(stance)) throw new IllegalArgumentException("stance");
                String targetName = strField(args, "target_name", "");
                if ("SHIELD".equals(stance) && targetName.isEmpty()) {
                    if (!state.body.shield(null, tick)) throw new ActionUnavailable("NO_SHIELD");
                    break;
                }
                LivingEntity living = findLivingTarget(state, bot, targetName);
                if ("SHIELD".equals(stance)) {
                    if (!state.body.shield(living.getUniqueId(), tick)) throw new ActionUnavailable("NO_SHIELD");
                } else if (!state.body.fight(living.getUniqueId(), "FLEE".equals(stance), tick)) {
                    throw new ActionUnavailable("TARGET_NOT_ELIGIBLE");
                }
            }
            case "perform_gesture" -> {
                String gesture = strField(args, "gesture", "").toUpperCase(Locale.ROOT);
                switch (gesture) {
                    case "WAVE" -> bot.swingMainHand();
                    case "NOD", "SHAKE_HEAD" -> state.body.gesture(gesture, tick);
                    default -> throw new IllegalArgumentException("gesture");
                }
            }
            default -> throw new IllegalArgumentException("tool");
        }
    }
    private void setGoal(State state, JsonObject args, UUID requester, String requesterName) {
        JsonArray steps = args.getAsJsonArray("steps");
        if (steps == null || steps.isEmpty() || steps.size() > 16) throw new IllegalArgumentException("goal");
        String rawDesc = strField(args, "description", "连续任务");
        String description = rawDesc.replaceAll("[\\p{Cntrl}]", " ").strip();
        if (description.isEmpty()) description = "连续任务";
        if (description.length() > 120) description = description.substring(0, 120);
        if (state.body.surfacing()) throw new ActionUnavailable("SURFACING_IN_PROGRESS");
        List<AiIntent> actions = new ArrayList<>();
        Set<String> allowed = Set.of(
                "move_to_target", "turn", "build_shelter", "interact_block", "inspect_furnace", "craft_goal", "gather_resource", "dig_tunnel", "descend_pillar",
                "smelt_item", "container_action", "sleep_in_bed", "give_item", "equip_best_gear",
                "set_mode", "combat_response", "perform_gesture", "organize_inventory",
                "remember_landmark", "forget_landmark");
        for (JsonElement step : steps) {
            JsonObject value = step.getAsJsonObject();
            String tool = strField(value, "tool", "");
            if (!allowed.contains(tool)) throw new IllegalArgumentException("goal tool: " + tool);
            JsonElement argEl = value.get("arguments");
            JsonObject stepArgs = argEl != null && argEl.isJsonObject() ? argEl.getAsJsonObject().deepCopy() : new JsonObject();
            actions.add(new AiIntent(tool, stepArgs));
        }
        if (!"IDLE".equals(state.body.task())) state.body.stop();
        state.craftGoal = null;
        state.gatherGoal = null;
        state.lastBlocker = null;
        state.goal = new Goal(description, requester, requesterName, actions);
        remember(state, "GOAL_STARTED " + description);
    }

    private void onGoalResult(State state, AiBody.TaskResult result) {
        Goal goal = state.goal;
        if (goal == null || goal.runningTask == null || !goal.runningTask.equals(result.id())) return;
        goal.runningTask = null;
        if (result.status() == AiBody.TaskStatus.SUCCEEDED) {
            goal.current = null;
            goal.interruptions = 0;
            goal.retries = 0;
        } else if (result.status() == AiBody.TaskStatus.PARTIAL) {
            state.lastBlocker = "INVENTORY_FULL";
            remember(state, "GOAL_PARTIAL " + goal.description + " collected=" + result.completedCount() + " reason=INVENTORY_FULL");
            state.goal = null;
        } else if (result.retryable() && ++goal.retries <= 3) {
            goal.notBefore = System.currentTimeMillis() + 500L;
            remember(state, "GOAL_RETRY " + goal.description + " reason=" + result.outcome());
        } else if (result.status() == AiBody.TaskStatus.INTERRUPTED && goal.pausedBySleep) {
            goal.pausedBySleep = false;
            remember(state, "GOAL_PAUSED " + goal.description + " reason=SLEEP");
        } else if (result.status() == AiBody.TaskStatus.INTERRUPTED && (state.body.inCombat() || state.body.surfacing()
                || "EAT".equals(state.body.task()) || "COLLECT_DROP".equals(state.body.task())
                || System.currentTimeMillis() - state.lastDanger < 3000)
                && ++goal.interruptions <= 5) {
            remember(state, "GOAL_PAUSED " + goal.description);
        } else {
            state.lastBlocker = result.outcome();
            remember(state, "GOAL_FAILED " + goal.description + " reason=" + result.outcome());
            state.goal = null;
        }
    }

    private void advanceGoal(State state) {
        Goal goal = state.goal;
        if (goal == null || goal.runningTask != null || state.craftGoal != null || state.gatherGoal != null) return;
        if (System.currentTimeMillis() < goal.notBefore) return;
        if (System.currentTimeMillis() >= goal.deadline) {
            state.lastBlocker = "GOAL_TIMEOUT";
            remember(state, "GOAL_FAILED " + goal.description + " reason=TIMEOUT"); state.goal = null; dispatch(state); return;
        }
        Player bot = bot(state);
        if (bot == null || !bot.isValid()) { state.goal = null; return; }
        state.executingGoalStep = true;
        try {
            int instantSteps = 0;
            while (goal != null && goal.runningTask == null && state.craftGoal == null && state.gatherGoal == null) {
                if (goal.current == null) goal.current = goal.remaining.pollFirst();
                if (goal.current == null) {
                    state.lastBlocker = null;
                    remember(state, "GOAL_SUCCEEDED " + goal.description);
                    state.goal = null;
                    notifySkillOutcome(state, "GOAL_VERIFIED: 完成计划 " + goal.description);
                    return;
                }
                state.snapshot = AiPerception.capture(bot, state.body.taskDescription(), config.getDouble("event-engine.perception-radius", 24));
                UUID previousTask = state.body.taskId();
                execute(state, goal.current, goal.requester, goal.requesterName);
                if (state.craftGoal != null || state.gatherGoal != null) {
                    break;
                }
                UUID nextTask = state.body.taskId();
                if (nextTask != null && !nextTask.equals(previousTask)) {
                    goal.runningTask = nextTask;
                    state.body.taskRequester(goal.requester);
                    break;
                }
                if (isInstantGoalStep(goal.current)) {
                    goal.current = null;
                    goal.retries = 0;
                    goal.interruptions = 0;
                    if (++instantSteps >= 8) break;
                    continue;
                }
                throw new ActionUnavailable("GOAL_STEP_NOT_STARTED");
            }
        } catch (RuntimeException failure) {
            String reason = failure instanceof ActionUnavailable ? failure.getMessage() : "INVALID_STEP";
            state.lastBlocker = reason;
            remember(state, "GOAL_FAILED " + goal.description + " reason=" + reason);
            state.goal = null;
            notifySkillOutcome(state, "GOAL_FAILED: " + goal.description + " reason=" + reason);
        } finally {
            state.executingGoalStep = false;
        }
    }
    private static boolean isInstantGoalStep(AiIntent intent) {
        if (Set.of("organize_inventory", "remember_landmark", "forget_landmark", "equip_best_gear", "set_mode")
                .contains(intent.name())) return true;
        if ("interact_block".equals(intent.name()) || "inspect_furnace".equals(intent.name()) || "turn".equals(intent.name())) return true;
        if ("give_item".equals(intent.name()) && boolField(intent.arguments(), "drop_here", false)) return true;
        if ("perform_gesture".equals(intent.name())) {
            String gesture = strField(intent.arguments(), "gesture", "").toUpperCase(Locale.ROOT);
            return "WAVE".equals(gesture);
        }
        return false;
    }

    private static void extendTaskDeadline(State state) {
        long finish = System.currentTimeMillis() + state.body.taskTimeLimit() * 50L + 60_000L;
        if (state.gatherGoal != null) state.gatherGoal.deadline = Math.max(state.gatherGoal.deadline, finish);
        if (state.goal != null) state.goal.deadline = Math.max(state.goal.deadline, finish);
        if (state.craftGoal != null) state.craftGoal.deadline = Math.max(state.craftGoal.deadline, finish);
    }

    private void onCraftResult(State state, Player bot, AiBody.TaskResult result) {
        CraftGoal cg = state.craftGoal;
        if (cg == null || cg.runningTask == null || !cg.runningTask.equals(result.id())) return;
        cg.runningTask = null;
        if (result.status() == AiBody.TaskStatus.SUCCEEDED) {
            cg.retries = 0;
            state.lastBlocker = null;
        } else if (result.status() == AiBody.TaskStatus.INTERRUPTED && (cg.pausedBySleep || state.body.inCombat() || state.body.surfacing()
                || "EAT".equals(state.body.task()) || "COLLECT_DROP".equals(state.body.task())
                || System.currentTimeMillis() - state.lastDanger < 4000)) {
            cg.resumeSmelting = "SMELT".equals(result.task());
            cg.pausedBySleep = false;
            remember(state, "CRAFT_GOAL_PAUSED item=" + cg.target.name());
        } else if (result.status() == AiBody.TaskStatus.PARTIAL) {
            failCraftGoal(state, "INVENTORY_FULL collected=" + result.completedCount());
        } else if (result.retryable() && ++cg.retries <= 3) {
            state.lastBlocker = result.outcome();
        } else {
            failCraftGoal(state, result.outcome());
        }
    }

    private boolean miningEnabled(State state) {
        return !state.modeStay && config.getBoolean("behavior.mining.enabled", true);
    }

    private int miningLimit() {
        return Math.clamp(config.getInt("behavior.mining.max-steps", 160), 1, 160);
    }

    private boolean startResourceTask(State state, Player bot, String key, AiResourceScript script) {
        boolean started = script.start(bot, state.body, key, state.unavailableResources, miningEnabled(state),
                miningLimit(), config.getDouble("event-engine.perception-radius", 24), tick);
        if (started && "TUNNEL".equals(state.body.task()) && state.goals.place("entrance",bot) == null)
            state.goals.mark("entrance", bot.getLocation());
        return started;
    }

    private void stepCraftGoal(State state, Player bot) {
        CraftGoal cg = state.craftGoal;
        if (cg == null || cg.runningTask != null) return;
        int gained = AiResourceHelper.countMaterialInInventory(bot, cg.target) - cg.baselineCount;
        if (gained >= cg.targetAdditional) {
            state.craftGoal = null;
            state.lastBlocker = null;
            String verified = "CRAFT_VERIFIED item=" + cg.target.name() + " count=" + gained;
            remember(state, verified);
            if (state.goals.current != null) {
                if (!state.goals.prerequisite) finishWork(state,null);
                else { state.goals.prerequisite = false; state.goals.next = 0; }
                return;
            }
            if (state.goal != null) {
                state.goal.current = null;
            } else {
                notifySkillOutcome(state, verified);
            }
            return;
        }
        if (System.currentTimeMillis() >= cg.deadline || cg.steps >= 96) {
            failCraftGoal(state, System.currentTimeMillis() >= cg.deadline ? "CRAFT_TIMEOUT" : "CRAFT_STEP_LIMIT");
            return;
        }
        if (cg.resumeSmelting) {
            cg.resumeSmelting = false;
            if (state.body.resumeSmelting(tick)) {
                extendTaskDeadline(state);
                cg.runningTask = state.body.taskId();
                state.body.taskRequester(cg.requester);
                return;
            }
        }
        Location tableHint = state.body.lastPlacedTable();
        if (tableHint == null) tableHint = state.goals.place("table",bot);
        if (!cg.tables.ready(bot.getLocation(), tableHint)) return;
        cg.steps++;
        var tableBlock = cg.tables.found();
        int remaining = cg.targetAdditional - gained;
        AiDependencyPlanner.Step step = AiDependencyPlanner.nextStep(
                bot.getInventory(), cg.target, remaining, tableBlock != null, true);
        if (step.kind() == AiDependencyPlanner.ActionKind.SMELT_RESOURCE) {
            Material input = AiDependencyPlanner.findAvailableSmeltInput(bot.getInventory(), step.target());
            if (input != null && AiFacilities.forSmelting(bot.getLocation(), 16, input) == null) {
                step = AiDependencyPlanner.nextStep(bot.getInventory(), cg.target, remaining, tableBlock != null, false);
            }
        }
        switch (step.kind()) {
            case CRAFT_INVENTORY -> state.body.craft(step.target().name(), null, tick);
            case CRAFT_AT_TABLE -> {
                if (tableBlock == null) { failCraftGoal(state, "MISSING_CRAFTING_TABLE"); return; }
                Location tLoc = tableBlock.getLocation().add(0.5, 0.5, 0.5);
                if (bot.getEyeLocation().distanceSquared(tLoc) > 20.25) {
                    state.body.move(tableBlock.getLocation().add(0.5, 0, 0.5), tick);
                } else {
                    state.body.craft(step.target().name(), tableBlock.getLocation(), tick);
                }
            }
            case PLACE_CRAFTING_TABLE -> state.body.placeCraftingTable(tick);
            case GATHER_RESOURCE -> {
                if (!startResourceTask(state, bot, step.resourceKey(), cg.resources)) {
                    failCraftGoal(state, "NO_NEARBY_" + step.resourceKey());
                    return;
                }
            }
            case SMELT_RESOURCE -> {
                Material smeltIn = AiDependencyPlanner.findAvailableSmeltInput(bot.getInventory(), step.target());
                if (smeltIn == null) { failCraftGoal(state, "NO_SMELT_INPUT"); return; }
                state.body.smelt(smeltIn, step.auxiliary(), step.count(), null, tick);
                extendTaskDeadline(state);
            }
            default -> {
                failCraftGoal(state, step.reason());
                return;
            }
        }
        if ("TUNNEL".equals(state.body.task())) extendTaskDeadline(state);
        cg.runningTask = state.body.taskId();
        state.body.taskRequester(cg.requester);
    }

    private void failCraftGoal(State state, String reason) {
        CraftGoal cg = state.craftGoal;
        state.craftGoal = null;
        state.lastBlocker = reason;
        String msg = "CRAFT_FAILED item=" + (cg != null ? cg.target.name() : "?") + " reason=" + reason;
        remember(state, msg);
        if (state.goals.current != null) {
            finishWork(state,reason);
            return;
        }
        if (state.goal != null) {
            remember(state, "GOAL_FAILED " + state.goal.description + " reason=" + reason);
            state.goal = null;
        }
        notifySkillOutcome(state, msg);
    }

    private void onGatherResult(State state, Player bot, AiBody.TaskResult result) {
        GatherGoal gg = state.gatherGoal;
        if (gg == null || gg.runningTask == null || !gg.runningTask.equals(result.id())) return;
        gg.runningTask = null;
        if (state.goals.current != null && !state.goals.relocated && "TUNNEL_NO_SAFE_ROUTE".equals(result.outcome())
                && miningEnabled(state) && AiGoalScripts.moveToEntrance(bot,state.body,tick)) {
            state.goals.relocated = true;
            gg.runningTask = state.body.taskId();
            state.body.taskRequester(gg.requester);
            return;
        }
        if (state.goals.current != null && "TUNNEL_NEEDS_PICKAXE".equals(result.outcome())
                && AiGoalManager.required(gg.resourceKey) > AiGoalManager.tier(bot,false)) {
            state.goals.rememberShaft();
            state.gatherGoal = null;
            state.goals.next = 0;
            return;
        }
        if (result.status() == AiBody.TaskStatus.SUCCEEDED || "TARGET_CHANGED".equals(result.outcome())) {
            gg.retries = 0;
            state.lastBlocker = null;
        } else if (result.status() == AiBody.TaskStatus.INTERRUPTED && (gg.pausedBySleep || state.body.inCombat() || state.body.surfacing()
                || "EAT".equals(state.body.task()) || "COLLECT_DROP".equals(state.body.task())
                || System.currentTimeMillis() - state.lastDanger < 4000)) {
            gg.pausedBySleep = false;
            remember(state, "GATHER_GOAL_PAUSED resource=" + gg.resourceKey);
        } else if (result.status() == AiBody.TaskStatus.FAILED && !"TUNNEL".equals(result.task()) && ++gg.retries <= 3
                && !"INVENTORY_FULL_OR_NO_DROPS".equals(result.outcome())) {
            state.lastBlocker = result.outcome();
        } else {
            failGatherGoal(state, result.outcome());
        }
    }

    private void stepGatherGoal(State state, Player bot) {
        GatherGoal gg = state.gatherGoal;
        if (gg == null || gg.runningTask != null) return;
        int gained = AiResourceHelper.countResourceInInventory(bot, gg.resourceKey) - gg.baselineCount;
        if (gained >= gg.targetAdditional) {
            state.gatherGoal = null;
            state.lastBlocker = null;
            String verified = "GATHER_VERIFIED resource=" + gg.resourceKey + " count=" + gained;
            remember(state, verified);
            if (state.goals.current != null) {
                if (!state.goals.prerequisite) finishWork(state,null);
                else { state.goals.prerequisite = false; state.goals.next = 0; }
                return;
            }
            if (state.goal != null) {
                state.goal.current = null;
            } else if (AiMinePlan.supports(gg.resourceKey)) {
                miningResult(state, gg, verified, "采矿完成，背包净增加 " + gained + " 个目标资源。");
            } else {
                notifySkillOutcome(state, verified);
            }
            return;
        }
        if (System.currentTimeMillis() >= gg.deadline || ++gg.steps > 144) {
            failGatherGoal(state, "GATHER_TIMEOUT_OR_LIMIT");
            return;
        }
        if (!AiInventoryCapacity.hasEmptyStorage(bot)) {
            failGatherGoal(state, "INVENTORY_FULL");
            return;
        }
        if (!startResourceTask(state, bot, gg.resourceKey, gg.resources)) {
            failGatherGoal(state, AiMinePlan.supports(gg.resourceKey)
                    ? (state.modeStay ? "STAY" : "TUNNEL_DISABLED") : "NO_MORE_" + gg.resourceKey + "_NEARBY");
            return;
        }
        if ("TUNNEL".equals(state.body.task())) extendTaskDeadline(state);
        gg.runningTask = state.body.taskId();
        state.body.taskRequester(gg.requester);
    }

    private void failGatherGoal(State state, String reason) {
        GatherGoal gg = state.gatherGoal;
        state.gatherGoal = null;
        state.lastBlocker = reason;
        String msg = "GATHER_FAILED resource=" + (gg != null ? gg.resourceKey : "?") + " reason=" + reason;
        remember(state, msg);
        if (state.goals.current != null) {
            finishWork(state,reason);
            return;
        }
        if (state.goal != null) {
            remember(state, "GOAL_FAILED " + state.goal.description + " reason=" + reason);
            state.goal = null;
        }
        if (gg != null && AiMinePlan.supports(gg.resourceKey)) {
            miningResult(state, gg, msg, "采矿停止，" + AiMiningOrder.failure(reason));
        } else notifySkillOutcome(state, msg);
    }

    private void notifySkillOutcome(State state, String message) {
        if (state.pending.size() < 10) state.pending.add(message);
        if (!state.inFlight && state.debounce == null && state.autoFollowUpCount < 3) {
            state.autoFollowUpCount++;
            dispatch(state);
        }
    }

    private JsonObject buildScratchpad(State state, Player bot) {
        String goalDesc = null;
        String progress = null;
        if (state.craftGoal != null) {
            int gained = AiResourceHelper.countMaterialInInventory(bot, state.craftGoal.target) - state.craftGoal.baselineCount;
            goalDesc = "CRAFT " + state.craftGoal.target.name();
            progress = Math.max(0, gained) + "/" + state.craftGoal.targetAdditional + " (step " + state.craftGoal.steps + ")";
        } else if (state.gatherGoal != null) {
            int gained = AiResourceHelper.countResourceInInventory(bot, state.gatherGoal.resourceKey) - state.gatherGoal.baselineCount;
            goalDesc = "GATHER " + state.gatherGoal.resourceKey;
            progress = Math.max(0, gained) + "/" + state.gatherGoal.targetAdditional;
        } else if (state.goal != null) {
            goalDesc = state.goal.description;
            progress = "remaining=" + state.goal.remaining.size();
        }
        JsonObject plan = AiResourceHelper.buildScratchpad(
                goalDesc, progress, state.lastBlocker, state.memorySummary,
                state.modeAutoEat, state.modeCollectDrops, state.modeSelfDefense, state.modeStay);
        int depth = state.body.pillarDepth();
        if (depth > 0) plan.addProperty("pillar_descent_blocks", depth);
        if (state.goals.current != null) plan.addProperty("active_goal",state.goals.current.label());
        plan.addProperty("development_focus",state.goals.focus);
        plan.addProperty("goals_paused",state.goals.paused);
        var death = persistence.lastDeath(state.name, System.currentTimeMillis());
        if (death != null) plan.add("last_death", death);
        return plan;
    }

    private static Player resolveRecipientPlayer(Player bot, UUID requestSpeaker, String requestSpeakerName, String targetName) {
        if (targetName == null || targetName.isBlank()
                || targetName.equalsIgnoreCase("me") || targetName.equals("我")) {
            Player speaker = requestSpeaker == null ? null : Bukkit.getPlayer(requestSpeaker);
            if (speaker != null && speaker.isOnline() && speaker.getWorld().equals(bot.getWorld())) return speaker;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.getWorld().equals(bot.getWorld()) || BotIdentity.isBot(p)) continue;
            if (!targetName.isBlank() && p.getName().equalsIgnoreCase(targetName)) return p;
        }
        if (requestSpeaker != null) {
            Player speaker = Bukkit.getPlayer(requestSpeaker);
            if (speaker != null && speaker.isOnline() && speaker.getWorld().equals(bot.getWorld())) return speaker;
        }
        return null;
    }

    private boolean retryGatherAlternative(State state, Player bot, AiBody.TaskResult result, long now) {
        if (result.status() != AiBody.TaskStatus.FAILED) return false;
        boolean wood = "CHOP_WOOD".equals(result.task());
        boolean stone = "MINE_STONE".equals(result.task());
        if (!wood && !stone) return false;
        if (!Set.of("PATH_BLOCKED", "NO_REACHABLE_STAND", "TARGET_CHANGED", "BREAK_DENIED", "BREAK_CANCELLED", "NAVIGATION_BREAK_CANCELLED", "NAVIGATION_BREAK_DENIED", "NAVIGATION_PLACE_PROTECTED", "PARKOUR_UNAVAILABLE").contains(result.outcome())) {
            return false;
        }
        if (state.gatherRetries >= 3) return false;
        String resourceKey = state.gatherGoal != null ? state.gatherGoal.resourceKey
                : result.resourceType().isEmpty() ? (wood ? "LOG" : "STONE")
                : AiResourceHelper.normalizeResourceKey(result.resourceType());
        AiPerception.Snapshot fresh = AiPerception.capture(bot, state.body.taskDescription(), config.getDouble("event-engine.perception-radius", 24));
        Optional<AiPerception.BlockSeen> next = AiResourceHelper.findResourceBlock(
                bot, resourceKey, fresh.blocks(), state.unavailableResources, now);
        if (next.isEmpty()) return false;
        state.gatherRetries++;
        state.snapshot = fresh;
        state.body.gather(next.get(), wood, tick);
        state.body.taskRequester(result.requester());
        if (state.goal != null && state.goal.runningTask != null && state.goal.runningTask.equals(result.id())) {
            state.goal.runningTask = state.body.taskId();
        }
        if (state.craftGoal != null && state.craftGoal.runningTask != null && state.craftGoal.runningTask.equals(result.id())) {
            state.craftGoal.runningTask = state.body.taskId();
        }
        if (state.gatherGoal != null && state.gatherGoal.runningTask != null && state.gatherGoal.runningTask.equals(result.id())) {
            state.gatherGoal.runningTask = state.body.taskId();
        }
        return true;
    }

    private static void rememberUnavailableResource(State state, AiBody.TaskResult result, long now) {
        if (result.resourceKey().isEmpty()) return;
        long cooldown = switch (result.outcome()) {
            case "BREAK_DENIED", "BREAK_CANCELLED" -> 300_000L;
            case "PATH_BLOCKED", "NO_REACHABLE_STAND", "PARKOUR_UNAVAILABLE" -> 30_000L;
            case "NAVIGATION_BREAK_CANCELLED", "NAVIGATION_BREAK_DENIED", "NAVIGATION_PLACE_PROTECTED" -> 300_000L;
            case "TARGET_CHANGED", "TARGET_UNLOADED" -> 10_000L;
            default -> 0L;
        };
        if (cooldown == 0) return;
        state.unavailableResources.entrySet().removeIf(entry -> entry.getValue() <= now);
        if (state.unavailableResources.size() >= 128 && !state.unavailableResources.containsKey(result.resourceKey())) {
            state.unavailableResources.remove(state.unavailableResources.keySet().iterator().next());
        }
        state.unavailableResources.put(result.resourceKey(), now + cooldown);
    }

    private static void rememberUnavailableTrunk(State state, Player bot, String resource, long now) {
        String[] parts = resource.split(":", -1);
        if (parts.length != 4 || !parts[0].equals(bot.getWorld().getUID().toString())) return;
        int x, y, z;
        try { x = Integer.parseInt(parts[1]); y = Integer.parseInt(parts[2]); z = Integer.parseInt(parts[3]); }
        catch (NumberFormatException invalid) { return; }
        var world = bot.getWorld();
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        for (int dy = -6; dy <= 12; dy++) {
            int by = y + dy;
            if (by < world.getMinHeight() || by >= world.getMaxHeight()) continue;
            Material type = world.getBlockAt(x, by, z).getType();
            if (!org.bukkit.Tag.LOGS.isTagged(type)) continue;
            String key = AiBody.resourceKey(world.getUID(), x, by, z);
            if (state.unavailableResources.size() >= 128 && !state.unavailableResources.containsKey(key))
                state.unavailableResources.remove(state.unavailableResources.keySet().iterator().next());
            state.unavailableResources.put(key, now + 30_000L);
        }
    }

    private static String landmarkLabel(JsonObject args) {
        String label = strField(args, "label", "").replaceAll("[\\p{Cntrl}]+", " ").strip();
        if (label.isEmpty()) throw new IllegalArgumentException("label");
        if (label.length() > 32) label = label.substring(0, 32);
        return label;
    }
    private static Location landmarkDestination(State state, Player bot, String label) {
        AiMemoryRepository.Landmark landmark = state.landmarks.stream().filter(p -> p.label().equals(label))
                .findFirst().orElseThrow(() -> new ActionUnavailable("UNKNOWN_LANDMARK"));
        if (!landmark.world().equals(bot.getWorld().getName())) throw new ActionUnavailable("LANDMARK_DIFFERENT_WORLD");
        return new Location(bot.getWorld(), landmark.x() + .5, landmark.y(), landmark.z() + .5);
    }
    private static Location coordinateDestination(State state, Player bot, String identifier) {
        String[] parts = identifier.split(",", -1);
        if (parts.length != 3 || identifier.length() > 64) throw new IllegalArgumentException("coordinates");
        int x, y, z;
        try {
            x = (int) Math.floor(Double.parseDouble(parts[0].strip()));
            y = (int) Math.floor(Double.parseDouble(parts[1].strip()));
            z = (int) Math.floor(Double.parseDouble(parts[2].strip()));
        } catch (NumberFormatException invalid) { throw new IllegalArgumentException("coordinates"); }
        return new Location(bot.getWorld(), x + .5, y, z + .5);
    }
    /** Report asynchronous storage completion on the server thread. */
    private void memoryResult(State state, String result) {
        if (closed) return;
        try { Bukkit.getScheduler().runTask(plugin, () -> {
            if (!closed && bots.get(state.id) == state) stateChange(state, result, System.currentTimeMillis());
        }); } catch (RuntimeException ignored) { }
    }
    private static String optionalImpression(JsonObject args) {
        JsonElement value = args.get("impression");
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) return null;
        String text = value.getAsString().replaceAll("[\\p{Cntrl}]+", " ").strip();
        if (text.isEmpty()) return null;
        if (text.codePointCount(0, text.length()) > 100) {
            text = text.substring(0, text.offsetByCodePoints(0, 100));
        }
        return text;
    }
    private static int optionalAffinity(JsonObject args) {
        JsonElement value = args.get("affinity_delta");
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) return 0;
        double raw;
        try { raw = value.getAsDouble(); }
        catch (NumberFormatException ignored) { return 0; }
        if (!Double.isFinite(raw)) return 0;
        return (int) Math.max(-5, Math.min(5, Math.round(raw)));
    }
    private static void dropItem(Player bot, String material, int count) {
        if (material.isEmpty()) throw new IllegalArgumentException("item");
        var inventory = bot.getInventory();
        int remaining = Math.max(1, Math.min(64, count));
        int droppedTotal = 0;
        for (int slot = 0; slot < inventory.getStorageContents().length && remaining > 0; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!AiItemPolicy.ordinary(stack) || !stack.getType().name().equals(material)) continue;
            int amount = Math.min(remaining, stack.getAmount());
            ItemStack chunk = stack.clone(); chunk.setAmount(amount);
            Item dropped = bot.getWorld().dropItem(bot.getEyeLocation(), chunk);
            dropped.setThrower(bot.getUniqueId());
            PlayerDropItemEvent event = new PlayerDropItemEvent(bot, dropped);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled() || !dropped.isValid()) { dropped.remove(); return; }
            ItemStack current = inventory.getItem(slot);
            if (current == null || !current.isSimilar(chunk) || current.getAmount() < amount) { dropped.remove(); return; }
            if (current.getAmount() == amount) inventory.setItem(slot, null); else current.setAmount(current.getAmount() - amount);
            dropped.setVelocity(bot.getEyeLocation().getDirection().multiply(.25));
            remaining -= amount;
            droppedTotal += amount;
        }
        if (droppedTotal == 0) throw new ActionUnavailable("ITEM_NOT_IN_INVENTORY");
    }
    private static List<String> splitLongReplies(List<String> messages) {
        List<String> parts = new ArrayList<>();
        for (String message : messages) {
            if (message.length() <= 240 && message.codePoints().filter(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN).count() <= 45) {
                parts.add(message);
                continue;
            }
            StringBuilder part = new StringBuilder();
            for (int offset = 0; offset < message.length();) {
                int cp = message.codePointAt(offset); offset += Character.charCount(cp); part.appendCodePoint(cp);
                boolean hitPunctuation = part.codePointCount(0, part.length()) >= 20 && "，。！？；,.!?;".indexOf(cp) >= 0;
                if (parts.size() < 5 && (hitPunctuation || part.length() >= 180)) {
                    parts.add(part.toString().strip()); part.setLength(0);
                }
            }
            if (!part.isEmpty()) parts.add(part.toString().strip());
        }
        List<String> capped = new ArrayList<>();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (capped.size() >= 6) break;
            capped.add(p.length() > 240 ? p.substring(0, 240) : p);
        }
        return List.copyOf(capped);
    }
    private static List<String> extractChatMessages(JsonObject args) {
        List<String> validated = new ArrayList<>();
        JsonElement raw = args.get("messages");
        if (raw == null) raw = args.get("message");
        if (raw == null) raw = args.get("text");
        if (raw == null) return List.of();
        if (raw.isJsonArray()) {
            for (JsonElement part : raw.getAsJsonArray()) {
                if (part != null && part.isJsonPrimitive()) {
                    String text = part.getAsString().replaceAll("[\\p{Cntrl}§]", "").strip();
                    if (!text.isEmpty() && !text.startsWith("/")) validated.add(text);
                }
            }
        } else if (raw.isJsonPrimitive()) {
            String text = raw.getAsString().replaceAll("[\\p{Cntrl}§]", "").strip();
            if (!text.isEmpty() && !text.startsWith("/")) validated.add(text);
        }
        return validated;
    }
    private static String strField(JsonObject args, String key, String fallback) {
        JsonElement el = args.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return fallback;
        return el.getAsString().strip();
    }
    private static boolean boolField(JsonObject args, String key, boolean fallback) {
        JsonElement el = args.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return fallback;
        if (el.getAsJsonPrimitive().isBoolean()) return el.getAsBoolean();
        if (el.getAsJsonPrimitive().isString()) return Boolean.parseBoolean(el.getAsString().strip());
        return fallback;
    }
    private static double finiteAngle(JsonObject args, String key) {
        JsonElement value = args.get(key);
        if (value == null || value.isJsonNull()) return 0;
        try {
            double angle = value.getAsDouble();
            if (!Double.isFinite(angle) || angle < -180 || angle > 180) throw new IllegalArgumentException(key);
            return angle;
        } catch (UnsupportedOperationException | NumberFormatException failure) { throw new IllegalArgumentException(key, failure); }
    }
    private static int intField(JsonObject args, String key, int fallback, int min, int max) {
        JsonElement el = args.get(key);
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return fallback;
        try { return Math.max(min, Math.min(max, (int) Math.round(el.getAsDouble()))); }
        catch (NumberFormatException ignored) { return fallback; }
    }
    private static String normalizeMaterialName(String raw) {
        return raw.strip().toUpperCase(Locale.ROOT).replace(' ', '_');
    }
    private static String inferMoveTargetType(State state, String identifier) {
        if (identifier.matches("-?\\d+(?:\\.\\d+)?\\s*,\\s*-?\\d+(?:\\.\\d+)?\\s*,\\s*-?\\d+(?:\\.\\d+)?")) return "COORDS";
        if (state.landmarks.stream().anyMatch(p -> p.label().equals(identifier))) return "LANDMARK";
        if (findBlock(state, identifier).isPresent()) return "BLOCK";
        return "PLAYER";
    }
    private static Location findNearbyCraftingTable(State state, Player bot) {
        if (state.snapshot != null) {
            Optional<Location> fromSnap = state.snapshot.blocks().stream()
                    .filter(b -> b.material().equals("CRAFTING_TABLE"))
                    .filter(b -> bot.getWorld().isChunkLoaded(b.x() >> 4, b.z() >> 4))
                    .map(b -> new Location(bot.getWorld(), b.x(), b.y(), b.z()))
                    .filter(at -> bot.getEyeLocation().distanceSquared(at.clone().add(.5, .5, .5)) <= 25)
                    .findFirst();
            if (fromSnap.isPresent()) return fromSnap.get();
        }
        Location origin = bot.getLocation();
        for (int dx = -4; dx <= 4; dx++) for (int dy = -3; dy <= 3; dy++) for (int dz = -4; dz <= 4; dz++) {
            Location check = origin.clone().add(dx, dy, dz);
            if (check.getWorld().isChunkLoaded(check.getBlockX() >> 4, check.getBlockZ() >> 4)
                    && check.getBlock().getType() == org.bukkit.Material.CRAFTING_TABLE
                    && bot.getEyeLocation().distanceSquared(check.getBlock().getLocation().add(.5, .5, .5)) <= 25) {
                return check.getBlock().getLocation();
            }
        }
        return null;
    }
    private static Optional<AiPerception.BlockSeen> findBlock(State state, String identifier) {
        if (state.snapshot == null) return Optional.empty();
        List<AiPerception.BlockSeen> list = state.snapshot.blocks();
        if (identifier.matches("b\\d{1,7}")) {
            int index = Integer.parseInt(identifier.substring(1));
            if (index >= 0 && index < list.size()) return Optional.of(list.get(index));
        }
        String normalized = normalizeMaterialName(identifier);
        return list.stream().filter(b -> b.material().equalsIgnoreCase(normalized))
                .sorted(Comparator.comparing((AiPerception.BlockSeen b) -> !b.visible()).thenComparingDouble(AiPerception.BlockSeen::distance))
                .findFirst();
    }
    private LivingEntity findLivingTarget(State state, Player bot, String name) {
        if (name == null || name.isBlank()) throw new ActionUnavailable("ENTITY_NOT_VISIBLE");
        String query = name.strip();
        if (state.snapshot != null) {
            Optional<AiPerception.Seen> match = state.snapshot.entities().stream()
                    .filter(e -> e.name().equalsIgnoreCase(query) || e.id().equals(query) || e.kind().equalsIgnoreCase(query))
                    .findFirst();
            if (match.isPresent()) {
                Entity e = Bukkit.getEntity(UUID.fromString(match.get().id()));
                if (e instanceof LivingEntity living && living.isValid() && living.getWorld().equals(bot.getWorld())) return living;
            }
        }
        double radius = Math.min(64, Math.max(8, config.getDouble("event-engine.perception-radius", 24)));
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity entity : bot.getNearbyEntities(radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living) || entity.equals(bot) || !entity.isValid()) continue;
            boolean matched = entity.getUniqueId().toString().equals(query)
                    || entity.getType().name().equalsIgnoreCase(query)
                    || (entity instanceof Player p && p.getName().equalsIgnoreCase(query))
                    || entity.getName().equalsIgnoreCase(query);
            if (!matched) continue;
            double d = entity.getLocation().distanceSquared(bot.getLocation());
            if (d < bestDist) { bestDist = d; best = living; }
        }
        if (best != null) return best;
        throw new ActionUnavailable("ENTITY_NOT_VISIBLE");
    }
    // Called on memoryWorker; only the immutable result crosses to the main thread.
    private void refreshLandmarks(State state) throws Exception {
        List<AiMemoryRepository.Landmark> points = longTerm.landmarks(state.memoryKey);
        if (!closed) try {
            Bukkit.getScheduler().runTask(plugin, () -> { if (!closed && bots.get(state.id) == state) state.landmarks = points; });
        } catch (RuntimeException ignored) { }
    }
    private Player bot(State state) {
        var handle = manager.aiHandle(state.id);
        return handle == null ? null : handle.getBukkitEntity();
    }
    private boolean queueMemory(Runnable task) {
        try { memoryWorker.execute(task); return true; }
        catch (RejectedExecutionException full) { memoryRejected.incrementAndGet(); return false; }
    }
    private void logMemory(Exception error) { memoryFailures.incrementAndGet(); plugin.getLogger().warning("AI 玩家记忆存储失败: " + error.getClass().getSimpleName()); }
    private void remember(State state, String text) {
        while (state.memory.size() >= 15) state.memory.removeFirst();
        state.memory.addLast(text);
        if (++state.eventsSinceCompact >= 20) {
            state.eventsSinceCompact = 0;
            String snapshotSummary = text;
            queueMemory(() -> {
                try {
                    longTerm.compactInteractions(state.memoryKey, 12, snapshotSummary);
                    String updated = longTerm.summary(state.memoryKey);
                    if (!closed && !updated.isBlank()) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (!closed && bots.get(state.id) == state) state.memorySummary = updated;
                        });
                    }
                } catch (Exception e) { logMemory(e); }
            });
        }
    }
    private void checkpoint() {
        if (bots.isEmpty()) return;
        for (State state : bots.values()) {
            Player player = bot(state);
            if (!state.dying && player != null && player.isValid() && !player.isDead()) {
                persistence.goals(state.name,state.goals);
                persistence.capture(player, player.getLocation());
                persistence.modes(state.name, state.modeAutoEat, state.modeCollectDrops, state.modeSelfDefense, state.modeStay);
            }
        }
        persistence.save();
    }
    private void removeSaved(String name) {
        restores.remove(name.toLowerCase(Locale.ROOT));
        persistence.remove(name);
    }

    private void cancelRestoreRetry() {
        if (restoreRetry != null) restoreRetry.cancel();
        restoreRetry = null;
    }

    private void scheduleRestore(long delay) {
        if (closed || !config.getBoolean("module.enabled", true) || persistence.names().isEmpty()) return;
        if (restoreRetry != null) {
            if (delay >= 600L) return;
            cancelRestoreRetry();
        }
        restoreRetry = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            restoreRetry = null;
            restorePersistent();
        }, delay);
    }

    private void updateTicker() {
        if (closed) return;
        boolean enabled = config.getBoolean("module.enabled", true);
        if (!enabled) restores.clear();
        boolean active = enabled && (!bots.isEmpty() || restores.hasWork());
        ticker.setActive(active);
        if (!enabled || persistence.names().isEmpty()) cancelRestoreRetry();
        else if (!active) scheduleRestore(600L);
    }

    private void restorePersistent() {
        if (closed) return;
        cancelRestoreRetry();
        if (config.getBoolean("module.enabled", true)) {
            for (String key : persistence.names()) {
                if (restoreLocation(key) != null) restores.offer(key);
            }
        }
        updateTicker();
    }

    private Location restoreLocation(String key) {
        if (closed || !config.getBoolean("module.enabled", true) || !persistence.contains(key)) return null;
        if (bots.size() >= Math.max(1, config.getInt("module.max-concurrent-ai-players", 5))) return null;
        String name = persistence.name(key);
        if (bots.values().stream().anyMatch(state -> state.name.equalsIgnoreCase(name))) return null;
        Location saved = persistence.location(key);
        return saved == null || !saved.isWorldLoaded() ? null : saved;
    }

    private void restoreOne(String key, Location safe) {
        String name = persistence.name(key);
        Player player = null;
        try {
            restoring = true;
            player = spawn(safe, name);
            persistence.apply(key, player);
        } catch (RuntimeException failure) {
            if (player != null) {
                State state = bots.get(player.getUniqueId());
                if (state != null) discard(state);
                manager.removeBot(player.getUniqueId());
            }
            plugin.getLogger().warning("无法恢复 AI 玩家 " + name + " " + failure.getMessage());
        } finally {
            restoring = false;
        }
    }

    static boolean defeatCooldownActive(long now, long until) { return now < until; }
    // BotManager intentionally cancels vanilla death with CraftEngine, but still removes the bot.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAiDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        State state = bots.get(event.getEntity().getUniqueId());
        if (state == null) return;
        state.dying = true;
        Player player = event.getEntity();
        Player killer = player.getKiller();
        if (killer != null && !BotIdentity.isBot(killer)) {
            long until = System.currentTimeMillis() + 180_000L;
            defeatCooldowns.put(state.memoryKey, until);
            persistence.defeatCooldown(state.name, until);
        }
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setDroppedExp(0);
        Location respawn = player.getRespawnLocation();
        if (respawn == null || respawn.getWorld() == null) respawn = player.getWorld().getSpawnLocation();
        state.goals.mark("death",player.getLocation());
        state.goals.suspend();
        state.goals.current = new Job(Kind.RECOVER,"respawn",0,null,"重生",98);
        persistence.goals(state.name,state.goals);
        persistence.capture(player, respawn);
        var damage = event.getDamageSource();
        Entity attacker = damage.getCausingEntity();
        String source = attacker instanceof Player human ? human.getName()
                : attacker != null ? attacker.getType().name() : null;
        persistence.recordDeath(state.name, damage.getDamageType().getKey().getKey(), source, System.currentTimeMillis());
        persistence.save();
        scheduleRestore(2L);
    }
    private void queueAffinityRefresh(State state) {
        queueMemory(() -> { try { refreshAffinity(state); } catch (Exception e) { logMemory(e); } });
    }
    /** Runs on the memory worker and applies results in queue order on the main thread. */
    private void refreshAffinity(State state) throws java.sql.SQLException {
        Map<UUID, Integer> values = new HashMap<>();
        for (AiMemoryRepository.Social social : longTerm.allSocial(state.memoryKey)) {
            try { values.put(UUID.fromString(social.playerId()), social.affinity()); } catch (IllegalArgumentException ignored) { }
        }
        if (!closed) try { Bukkit.getScheduler().runTask(plugin, () -> {
            if (bots.get(state.id) == state) { state.affinity.clear(); state.affinity.putAll(values); state.affinityLoaded = true; }
        }); } catch (RuntimeException ignored) { }
    }
    @Override public void manageGoal(CommandSender sender, String name, String action, String value) {
        requireMainThread();
        State state = bots.values().stream().filter(b -> b.name.equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("找不到运行中的 AI 玩家。"));
        var g = state.goals;
        Player player = bot(state);
        if (player == null || state.dying) throw new IllegalArgumentException("机器人当前不可用。");
        switch (action.toLowerCase(Locale.ROOT)) {
            case "pause" -> {
                if (!g.paused) {
                    if (g.current != null) interruptWork(state);
                    else if (state.goal != null || state.gatherGoal != null || state.craftGoal != null)
                        throw new IllegalArgumentException("正在执行组合计划，请先取消计划。");
                    g.paused = true;
                }
            }
            case "resume" -> { g.paused = false; g.next = 0; wake(state,System.currentTimeMillis()); }
            case "cancel" -> {
                if (g.current != null) { interruptWork(state); g.cancelFirst(); }
                else if (state.goal != null || state.craftGoal != null || state.gatherGoal != null) interruptWork(state);
                else if (!g.queue.isEmpty()) g.cancelFirst();
                else interruptWork(state);
                g.next = System.currentTimeMillis()+10_000;
            }
            case "home" -> {
                if (g.place("home",player) == null) throw new IllegalArgumentException("尚未在此世界建家。");
                submit(state,player,new Job(Kind.HOME,"home",0,null,sender.getName(),85));
            }
            case "focus" -> {
                if (!Set.of("balanced","mining","building","farming","exploration","social").contains(value))
                    throw new IllegalArgumentException("请选择 balanced、mining、building、farming、exploration 或 social。");
                g.focus = value;
            }
            case "assist" -> {
                State peer = bots.values().stream().filter(b -> b != state && b.name.equalsIgnoreCase(value)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("请指定另一名在线机器人。"));
                submit(state,player,new Job(Kind.ASSIST,"share",0,null,peer.name,85));
            }
            case "queue" -> {
                sender.sendMessage("等待任务 " + g.queue.size());
                g.queue.stream().sorted(java.util.Comparator.comparingInt(Job::priority).reversed())
                        .forEach(job -> sender.sendMessage("[" + job.priority()+"] "+job.label()+" "+job.source()));
                return;
            }
            case "status" -> { }
            default -> throw new IllegalArgumentException("未知目标操作。");
        }
        if (!action.equalsIgnoreCase("status")) saveGoals(state);
        for (ItemStack tool : player.getInventory().getStorageContents()) {
            if (tool == null || !tool.getType().name().endsWith("_PICKAXE")) continue;
            int max = tool.getType().getMaxDurability();
            int damage = tool.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable meta ? meta.getDamage() : 0;
            sender.sendMessage(tool.getType()+" 耐久 "+(max-damage)+"/"+max);
        }
        sender.sendMessage(name + " 发展方向 " + g.focus + " " + (g.paused ? "暂停" : state.modeStay ? "待命" : state.sleeping ? "休眠" : "运行")
                + "，已完成 " + g.successes + "，队列 " + g.queue.size());
        sender.sendMessage("目标 " + (g.current == null ? "-" : g.current.label()+" 来源 "+g.current.source()+" 优先级 "+g.current.priority())
                + "，执行 " + state.body.taskDescription()+"，Y="+player.getLocation().getBlockY());
        if (state.gatherGoal != null) {
            GatherGoal gg = state.gatherGoal;
            sender.sendMessage(gg.resourceKey+" 新增 "+(AiResourceHelper.countResourceInInventory(player,gg.resourceKey)-gg.baselineCount)+"/"+gg.targetAdditional);
        }
        if (state.craftGoal != null) sender.sendMessage("合成 "+state.craftGoal.target+" 步骤 "+state.craftGoal.steps);
        sender.sendMessage("最近结果 "+g.last+"，阻碍 "+state.lastBlocker+"，地点 "+g.places.keySet());
    }

    @Override public void showAffinity(CommandSender requester, String botName, String playerName) {
        requireMainThread();
        State state = bots.values().stream().filter(s -> s.name.equalsIgnoreCase(botName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("找不到运行中的 AI 玩家。"));
        Player target = Bukkit.getPlayerExact(playerName);
        if (target == null || BotIdentity.isBot(target)) throw new IllegalArgumentException("找不到在线真人玩家。");
        if (!state.affinityLoaded) throw new IllegalArgumentException("好感度正在读取，请稍后再试。");
        requester.sendMessage(state.name + " 对 " + target.getName() + " 的好感度：" + state.affinity.getOrDefault(target.getUniqueId(), 50) + "/100。");
    }
    @Override public void close() {
        checkpoint();
        closed = true; HandlerList.unregisterAll(this); ticker.close();
        cancelRestoreRetry();
        manager.setAiRemovalListener(null);
        for (State state : bots.values()) {
            ++state.generation;
            cancelRequest(state);
            if (state.debounce != null) state.debounce.cancel();
            if (state.combatSummary != null) state.combatSummary.cancel();
        }
        for (State state : bots.values()) {
            if (manager.aiHandle(state.id) != null) state.body.stop();
            if (permissionUsers != null) permissionUsers.release(state.id);
        }
        restores.clear();
        AiCookingRecipes.clear();
        bots.clear(); workers.shutdownNow(); llm.close();
        persistence.close();
        memoryWorker.shutdown();
        try {
            if (!memoryWorker.awaitTermination(15, TimeUnit.SECONDS)) plugin.getLogger().severe("AI 数据队列未在关闭期限内写完");
        } catch (InterruptedException failure) { Thread.currentThread().interrupt(); }
    }
}
