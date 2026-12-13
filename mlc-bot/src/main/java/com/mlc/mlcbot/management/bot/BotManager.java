package com.mlc.mlcbot.management.bot;

import com.mlc.mlcbot.BotIdentity;
import com.mlc.mlcbot.BotService;
import com.mlc.mlcbot.management.pvp.BotSession;
import com.mlc.mlcbot.BotStrength;
import com.mlc.mlcbot.BotType;
import com.mlc.mlcbot.management.pvp.WildBotAccess;

import com.mlc.mlcbot.navigation.BotNavigator;
import com.mlc.mlcbot.navigation.SpawnSafety;
import com.mlc.mlcbot.nms.BotPlayer;
import com.mlc.mlcbot.nms.BotSkin;
import com.mlc.mlcbot.management.pvp.PvpBotManager;
import com.mlc.mlcbot.management.bot.BotControl;
import com.mlc.mlcbot.management.ai.AiBotEntities;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import com.mlc.mlcbot.management.DemandTicker;
import org.bukkit.util.Vector;

public final class BotManager implements BotService, BotControl, AiBotEntities, WildBotAccess, Listener, AutoCloseable {
    private final JavaPlugin plugin;
    private final PvpBotManager pvp;
    private final BotNameIndex nameIndex;
    private final Set<String> spawningNames = new HashSet<>();
    private final Map<UUID, ManagedBot> entities = new HashMap<>();
    private final SequencedMap<Long, ManagedBot> commandBots = new LinkedHashMap<>();
    private final DemandTicker ticker;
    private long tick;
    private long nextCommandId;
    private boolean closed;
    private Consumer<UUID> aiRemovalListener;

    private enum Kind { AFK, AI, NPC, PVP }

    private record ManagedBot(long commandId, UUID owner, BotPlayer handle, Kind kind, BotSession combat, BotRoute route) {
        boolean isIdle() { return kind == Kind.AFK || kind == Kind.AI; }
    }

    public BotManager(JavaPlugin plugin) {
        this.plugin = plugin;
        nameIndex = new BotNameIndex(net.minecraft.server.MinecraftServer.getServer().getPlayerList());
        pvp = new PvpBotManager(plugin, this::combatSession, this, this::isClosed);
        ticker = new DemandTicker(plugin, this::tick);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public void spawn(Player owner, BotType type, BotStrength strength) {
        spawnOwnedPvp(owner, type, strength);
    }

    public long spawnOwnedPvp(Player owner, BotType type, BotStrength strength) {
        return spawnAt(owner.getUniqueId(), findPracticeSpawn(owner), type, strength, null).commandId();
    }

    public SpawnedIdle spawnIdle(Player owner) {
        if (owner.isDead()) throw new IllegalArgumentException("请复活后再生成假人。");
        ManagedBot bot = spawnAt(owner.getUniqueId(), owner.getLocation(), null, null, null,
                Kind.AFK, owner.getName(), BotSkin.from(owner.getPlayerProfile()));
        return new SpawnedIdle(bot.commandId(), bot.handle().getGameProfile().name());
    }

    @Override public Player spawnAi(Location at, String name) {
        if (at == null || at.getWorld() == null) throw new IllegalArgumentException("生成位置必须指定世界。");
        if (name == null || !name.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("名称须为 1–16 位英文字母、数字或下划线。");
        }
        if (nameTaken(name)) throw new IllegalArgumentException("名称 " + name + " 已被占用。");
        return spawnAt(null, at, null, null, null,
                Kind.AI, name, BotSkin.AI_DEFAULT).handle().getBukkitEntity();
    }

    public BotPlayer aiHandle(UUID id) {
        ManagedBot bot = entities.get(id);
        return bot == null || bot.kind() != Kind.AI ? null : bot.handle();
    }

    @Override public void setAiRemovalListener(Consumer<UUID> listener) {
        this.aiRemovalListener = listener;
    }

    @Override public void setAiChunkLoading(UUID id, boolean enabled) {
        ManagedBot bot = entities.get(id);
        if (bot != null && bot.kind() == Kind.AI) {
            bot.handle().setChunkLoadingPaused(!enabled);
        }
    }

    @Override public boolean startCombat(UUID id, UUID targetId) {
        requireOpen();
        ManagedBot bot = entities.get(id);
        return bot != null && bot.kind() == Kind.AI
                && pvp.startAiCombat(null, bot.handle(), Bukkit.getPlayer(targetId));
    }

    @Override public boolean tickCombat(UUID id, long tick) {
        requireOpen();
        return pvp.tickAiCombat(id, tick);
    }

    @Override public void stopCombat(UUID id) {
        pvp.stopAiCombat(id);
    }

    public static String uniqueName(String stem, String ending, Predicate<String> taken) {
        for (int number = 1; ; number++) {
            String suffix = number == 1 && ending.isEmpty() ? "" : ending + "_" + number;
            String candidate = withSuffix(stem, suffix);
            if (!taken.test(candidate)) return candidate;
        }
    }

    private static String withSuffix(String stem, String suffix) {
        return stem.substring(0, Math.min(stem.length(), 16 - suffix.length())) + suffix;
    }

    private boolean nameTaken(String name) {
        return spawningNames.stream().anyMatch(name::equalsIgnoreCase)
                || entities.values().stream().anyMatch(bot -> name.equalsIgnoreCase(bot.handle().getGameProfile().name()))
                || Bukkit.getPlayerExact(name) != null;
    }

    public long spawnRoute(Player owner, List<Location> waypoints, boolean loop) {
        Location at = findPracticeSpawn(owner);
        return spawnAt(owner.getUniqueId(), at, null, null, new BotRoute(at.getWorld(), waypoints, loop)).commandId();
    }

    public Location findPracticeSpawn(Player owner) {
        requireOpen();
        if (owner.isDead()) {
            throw new IllegalArgumentException("请复活后再生成机器人。");
        }
        Location at = findSpawn(owner);
        if (at == null) throw new IllegalArgumentException("附近没有安全的生成位置，请移动到空旷地面。");
        return at;
    }

    /** Spawns a combat bot for a wilderness camp. */
    public void spawnWild(Location at) { pvp.spawnWild(at); }

    public WildBotAccess wildBots() { return pvp; }

    @Override
    public Player spawnIdle(Location at) {
        return spawnAt(null, at, null, null, null).handle().getBukkitEntity();
    }

    @Override
    public Player spawnPvp(Location at, BotType type, BotStrength strength) {
        return spawnAt(null, at, Objects.requireNonNull(type), Objects.requireNonNull(strength), null).handle().getBukkitEntity();
    }

    @Override
    public Player spawnRoute(Location at, List<Location> waypoints, boolean loop) {
        if (at.getWorld() == null) throw new IllegalArgumentException("生成位置必须指定世界。");
        return spawnAt(null, at, null, null, new BotRoute(at.getWorld(), waypoints, loop)).handle().getBukkitEntity();
    }

    private ManagedBot spawnAt(UUID owner, Location at, BotType type, BotStrength strength, BotRoute route) {
        Kind kind = type != null ? Kind.PVP : route != null ? Kind.NPC : Kind.AFK;
        return spawnAt(owner, at, type, strength, route, kind,
                "Bot_" + UUID.randomUUID().toString().substring(0, 8), BotSkin.DEFAULT);
    }

    private ManagedBot spawnAt(UUID owner, Location at, BotType type, BotStrength strength, BotRoute route,
                               Kind kind, String name, BotSkin skin) {
        requireOpen();
        if (owner != null) {
            Player creator = Bukkit.getPlayer(owner);
            if (creator != null && !creator.hasPermission("mlc.op")
                    && commandBots.values().stream().filter(bot -> owner.equals(bot.owner())).count() >= PLAYER_LIMIT) {
                throw new IllegalArgumentException("每位玩家最多拥有 3 个假人。");
            }
        }
        at.checkFinite();
        boolean ownedIdle = owner != null && (kind == Kind.AFK || kind == Kind.AI);
        if (at.getWorld() == null || !(ownedIdle ? isSafeIdleSpawn(at) : isSafeSpawn(at))) {
            throw new IllegalArgumentException("机器人需要生成在已加载且安全的空地上。");
        }
        String uniqueName = uniqueName(name, ownedIdle ? "_bot" : "", this::nameTaken);
        BotPlayer handle = new BotPlayer(plugin, at, uniqueName, skin, kind == Kind.AFK || kind == Kind.AI, kind == Kind.AI);
        BotSession session = type == null ? null : pvp.createSession(owner, type, strength, handle);
        ManagedBot bot = new ManagedBot(owner == null ? 0 : ++nextCommandId, owner, handle, kind, session, route);
        spawningNames.add(uniqueName);
        try {
            BotIdentity.mark(handle.getBukkitEntity());
            handle.getBukkitEntity().setGameMode(GameMode.SURVIVAL);
            if (session != null) {
                pvp.initialize(session);
            }
            // Clients must know the profile before the world tracker sends the PLAYER spawn packet.
            for (Player viewer : Bukkit.getOnlinePlayers()) sendProfile(viewer, bot);
            handle.level().addNewPlayer(handle);
            if (!handle.getBukkitEntity().isValid()) throw new IllegalStateException("假人实体生成失败。");
            handle.startPlayerChunkLoading();
            if (bot.isIdle()) nameIndex.add(handle);
            requireOpen();
        } catch (RuntimeException | LinkageError failure) {
            try {
                destroy(bot);
            } catch (RuntimeException | LinkageError cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        } finally {
            spawningNames.remove(uniqueName);
        }
        entities.put(handle.getUUID(), bot);
        ticker.setActive(true);
        if (owner != null) commandBots.put(bot.commandId(), bot);
        return bot;
    }

    /** Removes the most recently spawned command bot that still belongs to this owner. */
    public boolean remove(UUID owner) {
        for (ManagedBot bot : commandBots.reversed().values()) {
            if (owner.equals(bot.owner())) return removeBot(bot.handle().getUUID());
        }
        return false;
    }

    public boolean remove(UUID owner, long id) {
        ManagedBot bot = commandBots.get(id);
        return bot != null && owner.equals(bot.owner()) && removeBot(bot.handle().getUUID());
    }

    public int removeAll(UUID owner) {
        return removeOwned(owner, true);
    }

    private int removeOwned(UUID owner, boolean includeIdle) {
        int removed = 0;
        for (ManagedBot bot : new ArrayList<>(commandBots.values())) {
            if (owner.equals(bot.owner()) && (includeIdle || !bot.isIdle()) && removeBot(bot.handle().getUUID())) {
                removed++;
            }
        }
        return removed;
    }

    public List<CommandBot> list(UUID owner) {
        return commandBots.values().stream()
                .filter(bot -> owner.equals(bot.owner()))
                .map(bot -> new CommandBot(bot.commandId(), bot.kind() == Kind.AI ? "ai" : bot.isIdle() ? "afk"
                        : bot.kind() == Kind.NPC ? "npc" : "pvp/" + bot.combat().type.name(),
                        bot.handle().getBukkitEntity().getLocation()))
                .toList();
    }

    public List<MenuBot> menuBots(UUID owner, boolean all) {
        requireOpen();
        return entities.values().stream()
                .filter(bot -> all || owner.equals(bot.owner()))
                .map(bot -> new MenuBot(bot.handle().getUUID(), bot.owner(), bot.handle().getGameProfile().name(),
                        bot.kind().name(), bot.handle().getBukkitEntity().getLocation()))
                .sorted(java.util.Comparator.comparing(MenuBot::name).thenComparing(MenuBot::id))
                .toList();
    }

    public boolean removeFromMenu(Player actor, UUID id) {
        requireOpen();
        ManagedBot bot = entities.get(id);
        return bot != null && (actor.hasPermission("mlc.op") || actor.getUniqueId().equals(bot.owner()))
                && removeBot(id);
    }

    @Override
    public boolean removeBot(UUID entityId) {
        requireServerThread();
        ManagedBot bot = entities.remove(entityId);
        if (bot == null) return false;
        ticker.setActive(!entities.isEmpty());
        if (bot.owner() != null) commandBots.remove(bot.commandId(), bot);
        destroy(bot);
        return true;
    }

    private void destroy(ManagedBot bot) {
        if (bot.isIdle()) nameIndex.remove(bot.handle());
        try {
            if (bot.kind() == Kind.AI) {
                pvp.stopAiCombat(bot.handle().getUUID());
                if (aiRemovalListener != null) aiRemovalListener.accept(bot.handle().getUUID());
            }
            if (bot.combat() != null) pvp.closeSession(bot.combat());
        } finally {
            try {
                bot.handle().destroy();
            } finally {
                removeProfile(bot.handle());
            }
        }
    }

    private void requireOpen() {
        requireServerThread();
        if (closed) throw new IllegalStateException("机器人服务已关闭。");
    }

    private static void requireServerThread() {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("机器人服务必须在服务器主线程调用。");
    }

    private void tick() {
        ++tick;
        for (ManagedBot managed : new ArrayList<>(entities.values())) {
            Player bot = managed.handle().getBukkitEntity();
            if (entities.get(bot.getUniqueId()) != managed) continue;
            try {
                tickBot(managed, bot);
            } catch (RuntimeException | LinkageError error) {
                plugin.getLogger().log(Level.SEVERE, "mlc-bot 更新失败，正在移除机器人", error);
                removeBot(bot.getUniqueId());
            }
        }
    }

    private void tickBot(ManagedBot managed, Player bot) {
        BotSession session = managed.combat();
        Location at = bot.getLocation();
        if (bot.isDead() || !bot.isValid()
                || (!managed.isIdle() && !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4))
                || (session != null && pvp.isStopped(session))) {
            removeBot(bot.getUniqueId());
            return;
        }
        if (session != null) {
            pvp.tick(session, bot, tick);
        } else if (managed.route() != null) {
            managed.route().tick(managed.handle(), tick);
        } else if (managed.isIdle()) {
            managed.handle().startPlayerChunkLoading();
        }
    }

    private static Location findSpawn(Player owner) {
        Vector forward = owner.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) forward = new Vector(0, 0, 1);
        Location center = owner.getLocation().add(forward.normalize().multiply(3));
        for (int radius = 0; radius <= 2; radius++) {
            for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
                if (Math.max(Math.abs(x), Math.abs(z)) != radius) continue;
                for (int y : new int[]{0, 1, -1}) {
                    Location at = center.clone().add(x, y, z);
                    at.setX(at.getBlockX() + 0.5);
                    at.setY(at.getBlockY());
                    at.setZ(at.getBlockZ() + 0.5);
                    if (isSafeSpawn(at)) return at;
                }
            }
        }
        return null;
    }

    private static boolean isSafeIdleSpawn(Location at) {
        return BotNavigator.canStand(at) && at.getWorld().getWorldBorder().isInside(at);
    }

    public static boolean isSafeSpawn(Location at) {
        return SpawnSafety.canSpawn(at);
    }

    private static void sendProfile(Player viewer, ManagedBot bot) {
        ((CraftPlayer) viewer).getHandle().connection.send(new ClientboundPlayerInfoUpdatePacket(profileActions(bot.isIdle()), List.of(bot.handle())));
    }

    static EnumSet<ClientboundPlayerInfoUpdatePacket.Action> profileActions(boolean listed) {
        var actions = EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE);
        if (listed) actions.add(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED);
        return actions;
    }

    private static void removeProfile(BotPlayer bot) {
        var packet = new ClientboundPlayerInfoRemovePacket(List.of(bot.getUUID()));
        for (Player viewer : Bukkit.getOnlinePlayers()) ((CraftPlayer) viewer).getHandle().connection.send(packet);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        for (ManagedBot bot : new ArrayList<>(entities.values())) {
            if (bot.isIdle() && bot.handle().getGameProfile().name().equalsIgnoreCase(event.getPlayer().getName())) {
                removeBot(bot.handle().getUUID());
                continue;
            }
            sendProfile(event.getPlayer(), bot);
        }
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { removeOwned(event.getPlayer().getUniqueId(), false); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        UUID id = event.getEntity().getUniqueId();
        if (!entities.containsKey(id)) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
        event.setKeepInventory(true);
        event.deathMessage(null);
        // CraftEngine's loot listener expects a logged-in user for player deaths.
        if (Bukkit.getPluginManager().isPluginEnabled("CraftEngine")) event.setCancelled(true);
        // Defer native entity removal until its death handling has returned.
        Bukkit.getScheduler().runTask(plugin, () -> removeBot(id));
    }

    private BotSession combatSession(UUID id) {
        ManagedBot bot = entities.get(id);
        return bot == null ? null : bot.combat();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        ManagedBot bot = entities.get(event.getPlayer().getUniqueId());
        // Practice kits must not generate loot; survival AI gathers real drops.
        if (bot != null && bot.kind() == Kind.PVP) {
            event.setDropItems(false);
            event.setExpToDrop(0);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        for (ManagedBot bot : new ArrayList<>(entities.values())) {
            if (bot.isIdle()) continue;
            Location at = bot.handle().getBukkitEntity().getLocation();
            if (at.getWorld().equals(event.getWorld()) && (at.getBlockX() >> 4) == event.getChunk().getX()
                    && (at.getBlockZ() >> 4) == event.getChunk().getZ()) removeBot(bot.handle().getUUID());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        for (ManagedBot bot : new ArrayList<>(entities.values())) {
            if (bot.handle().getBukkitEntity().getWorld().equals(event.getWorld())) removeBot(bot.handle().getUUID());
        }
    }

    public boolean isClosed() {
        return closed;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        ticker.close();
        HandlerList.unregisterAll(this);
        for (UUID id : new ArrayList<>(entities.keySet())) {
            try {
                removeBot(id);
            } catch (RuntimeException | LinkageError error) {
                plugin.getLogger().log(Level.SEVERE, "mlc-bot 关闭时未能清理机器人 " + id, error);
            }
        }
        pvp.close();
    }
}
