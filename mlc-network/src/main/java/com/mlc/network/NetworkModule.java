package com.mlc.network;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.PacketSide;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientSettings;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDamageEvent;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMoveAndRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.PortalType;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.logging.Level;

public final class NetworkModule implements Listener, AutoCloseable {
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final JavaPlugin plugin;
    private final File file;
    private final ChunkOptimizer chunks;
    private final EntityVisibility visibility;
    private final TrafficMonitor trafficMonitor = new TrafficMonitor();
    private final PacketAnalyser packetAnalyser = new PacketAnalyser();
    private final NetworkPipeline pipeline = new NetworkPipeline(trafficMonitor, packetAnalyser);
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    private volatile NetworkSettings settings;
    private PortalRules portals;
    private ServerTracking tracking;
    private ServerTracking.ChunkRate chunkRate;
    private ServerTracking.SendDistance sendDistance;
    private BukkitTask loop;
    private volatile long tick;
    private long lastSample;
    private long lastLatencySample;
    private long nextPacketWarning;

    private final LongAdder skippedMovementPackets = new LongAdder();
    private final LongAdder throttledChunkTicks = new LongAdder();
    private final LongAdder latencyAdjustments = new LongAdder();

    private final PacketListenerAbstract lowestPackets = new LowestPackets();
    private final PacketListenerAbstract highestPackets = new HighestPackets();

    private static final class Session {
        long activity = System.nanoTime();
        long earliestAfk;
        boolean spectating;
        boolean inAfk;
        long highSince;
        long lowSince;
        int oldDistance = -1;
        volatile int appliedDistance = -1;
        int clientDistanceBeforeLimit;
        volatile long throttleUntil;
        volatile AfkPackets.Position idlePosition;
        final Map<Integer, MovementState> movement = new ConcurrentHashMap<>();
    }

    private record Rotation(float yaw, float pitch) {}
    private record MovementState(boolean grounded, Rotation rotation) {}

    public NetworkModule(JavaPlugin plugin) {
        this(plugin, id -> true);
    }

    public NetworkModule(JavaPlugin plugin, Predicate<UUID> chunkOptimizationAllowed) {
        chunks = new ChunkOptimizer(chunkOptimizationAllowed);
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "mlc-network.yml");
        visibility = new EntityVisibility(plugin);
    }

    public void start() {
        if (!file.isFile()) plugin.saveResource(file.getName(), false);
        plugin.registerCommand("mlcnetwork", "管理网络优化", new NetworkCommand());
        try {
            reload();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "mlc-network 未启用，请检查配置后运行 /mlcnetwork reload", e);
        }
    }

    private void reload() throws Exception {
        var yaml = new YamlConfiguration();
        yaml.load(file);
        NetworkSettings next = NetworkSettings.read(yaml);
        PortalRules nextPortals = new PortalRules(new File(plugin.getDataFolder(), "mlc-portals.yml"),
            plugin.getLogger(), next.portalMobAi().enabled());

        ServerTracking nextTracking = next.tracking().enabled() ? new ServerTracking() : null;
        ServerTracking.ChunkRate nextRate = next.dynamic().enabled() ? new ServerTracking.ChunkRate() : null;
        ServerTracking.SendDistance nextDistance = next.latency().enabled() ? new ServerTracking.SendDistance() : null;

        if (tracking != null) tracking.restore();
        try {
            applyTracking(nextTracking, next.tracking());
        } catch (RuntimeException error) {
            if (nextTracking != null) nextTracking.restore();
            if (settings != null) applyTracking(tracking, settings.tracking());
            throw error;
        }
        tracking = nextTracking;
        chunkRate = nextRate;

        NetworkSettings previous = settings;
        chunks.configure(next.chunks());
        visibility.configure(next.culling(), next.afk());
        trafficMonitor.configure(next.trafficMonitor());
        boolean dynamicEnabled = nextRate != null;
        trafficMonitor.setForceRecord(dynamicEnabled);
        pipeline.configure(dynamicEnabled, this::onPlayerTrafficSpike);
        settings = next;
        if (portals != null) portals.close();
        portals = nextPortals;

        lastSample = System.nanoTime();
        lastLatencySample = lastSample - TimeUnit.SECONDS.toNanos(15);

        for (Player player : Bukkit.getOnlinePlayers()) {
            Session session = sessions.get(player.getUniqueId());
            if (session == null) continue;
            if (previous != null && previous.chunks().enabled() && !next.chunks().enabled()) chunks.restore(player);
            if (previous != null && !previous.culling().equals(next.culling())) {
                visibility.clearCulling(player);
            }
            if (previous != null && !previous.afk().equals(next.afk())) {
                exitAfk(player, session, previous.afk());
                session.earliestAfk = lastSample + TimeUnit.SECONDS.toNanos(next.afk().minimumActivateDelaySeconds());
            }
            if (previous != null && !previous.latency().equals(next.latency())) restoreDistance(player, session);
            if (!next.skipEmptyMovement() || next.esuZeroMovement()
                    || (previous != null && previous.esuZeroMovement())) {
                session.movement.clear();
            }
            session.throttleUntil = 0;
        }
        sendDistance = nextDistance;
        if (loop == null) {
            Bukkit.getPluginManager().registerEvents(this, plugin);
            Bukkit.getPluginManager().registerEvents(visibility, plugin);
            for (Player player : Bukkit.getOnlinePlayers()) add(player, true);
            PacketEvents.getAPI().getEventManager().registerListener(lowestPackets);
            PacketEvents.getAPI().getEventManager().registerListener(highestPackets);
            loop = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
        }
        pipeline.syncOnlinePlayers(Bukkit.getOnlinePlayers());
    }

    private boolean onPlayerTrafficSpike(UUID playerId, long playerIntervalBytes) {
        NetworkSettings config = this.settings;
        if (config == null || !config.dynamic().enabled()) return false;
        if (trafficMonitor.lastOutgoingBytes() >= config.dynamic().totalBytes()
                && playerIntervalBytes >= config.dynamic().playerBytes()) {
            Session session = sessions.get(playerId);
            if (session != null) {
                session.throttleUntil = Math.max(session.throttleUntil, tick + config.dynamic().ticks());
            }
            return true;
        }
        return false;
    }

    private static void applyTracking(ServerTracking adapter, NetworkSettings.Tracking config) {
        if (adapter == null) return;
        adapter.applyTypes(config);
        adapter.updateAllTrackedEntities(config);
    }

    private void add(Player player, boolean scanImmediately) {
        Session session = new Session();
        NetworkSettings cfg = settings;
        if (cfg != null) {
            session.earliestAfk = System.nanoTime() + TimeUnit.SECONDS.toNanos(cfg.afk().minimumActivateDelaySeconds());
        }
        sessions.put(player.getUniqueId(), session);
        chunks.add(player);
        visibility.add(player, scanImmediately);
        pipeline.attach(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent event) {
        add(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        visibility.restore(player);
        Session session = sessions.remove(player.getUniqueId());
        if (session != null) restoreDistance(player, session);
        pipeline.remove(player.getUniqueId());
        trafficMonitor.remove(player.getUniqueId());
        chunks.remove(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void changedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        visibility.restore(player);
        visibility.add(player, false);
        chunks.onWorldChanged(player);
        Session session = sessions.get(player.getUniqueId());
        if (session != null) {
            restoreDistance(player, session);
            session.movement.clear();
            session.throttleUntil = 0;
        }
        active(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void entityAdded(EntityAddToWorldEvent event) {
        var entity = event.getEntity();
        var config = settings.tracking();
        if (tracking == null || !config.appliesTo(entity.getType())) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (tracking != null && entity.isValid()) tracking.apply(entity, settings.tracking());
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void managePortal(PlayerInteractEvent event) {
        portals.interact(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void entityPortal(EntityPortalEvent event) {
        var config = settings.portalMobAi();
        var entity = event.getEntity();
        if (!config.enabled() || event.getPortalType() != PortalType.NETHER
                || !(entity instanceof Enemy enemy) || entity.customName() != null
                || entity instanceof Tameable tameable && tameable.isTamed()
                || !entity.getPassengers().isEmpty() || config.excluded().contains(entity.getType())
                || !portals.shouldDisableAi(entity)) return;
        if (entity instanceof Mob mob) {
            mob.setTarget(null);
            mob.setAware(false);
        } else {
            enemy.setAI(false);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void spawnerSpawn(SpawnerSpawnEvent event) {
        var config = settings.spawnerMobAi();
        if (config.enabled() && event.getEntity() instanceof LivingEntity entity
                && !config.excluded().contains(entity.getType())) entity.setAI(false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        boolean moved = from.getWorld() != to.getWorld()
            || from.distanceSquared(to) >= (1.0 / 128.0)
            || Math.abs(from.getYaw() - to.getYaw()) >= 0.5f
            || Math.abs(from.getPitch() - to.getPitch()) >= 0.5f;
        if (moved) active(event.getPlayer());

        var config = settings.chunks();
        if (!config.enabled() || !config.lavaPool() || !event.hasChangedBlock()) return;
        var world = to.getWorld();
        int x = to.getBlockX();
        int y = to.getBlockY();
        int z = to.getBlockZ();
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        int top = Math.min(y + 1, world.getMaxHeight() - 1);
        for (int checkY = Math.max(y - 1, world.getMinHeight()); checkY <= top; checkY++) {
            if (world.getBlockAt(x, checkY, z).getType() == org.bukkit.Material.LAVA) {
                chunks.reveal(event.getPlayer(), x, y, z);
                break;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void startSpectate(PlayerStartSpectatingEntityEvent event) {
        Player player = event.getPlayer();
        Session session = sessions.get(player.getUniqueId());
        if (session == null) return;
        session.spectating = true;
        exitAfk(player, session, settings.afk());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void stopSpectate(PlayerStopSpectatingEntityEvent event) {
        Player player = event.getPlayer();
        Session session = sessions.get(player.getUniqueId());
        if (session == null) return;
        session.spectating = false;
        active(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) {
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE) {
            Session session = sessions.get(event.getPlayer().getUniqueId());
            if (session != null) session.activity = System.nanoTime();
            return;
        }
        active(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void interact(PlayerInteractEvent event) {
        active(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void damageBlock(BlockDamageEvent event) {
        active(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void inventory(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) active(player);
    }

    private void active(Player player) {
        Session session = sessions.get(player.getUniqueId());
        if (session == null) return;
        session.activity = System.nanoTime();
        if (session.inAfk || session.idlePosition != null) {
            exitAfk(player, session, settings.afk());
        }
    }

    private void enterAfk(Player player, Session session, NetworkSettings.Afk afk) {
        Location pos = player.getLocation();
        session.idlePosition = new AfkPackets.Position(((CraftWorld) pos.getWorld()).getHandle(),
            pos.getX(), pos.getY(), pos.getZ());
        if (session.inAfk) return;
        session.inAfk = true;
        if (afk.messagesEnabled()) {
            if (!afk.activatedMessage().isEmpty()) {
                player.sendMessage(MINI.deserialize(afk.activatedMessage()));
            }
            if (!afk.activatedSubtitle().isEmpty()) {
                player.showTitle(Title.title(
                    Component.empty(),
                    MINI.deserialize(afk.activatedSubtitle()),
                    Title.Times.times(Duration.ZERO, Duration.ofDays(365), Duration.ZERO)
                ));
            }
        }
    }

    private void exitAfk(Player player, Session session, NetworkSettings.Afk afk) {
        session.idlePosition = null;
        if (!session.inAfk) return;
        session.inAfk = false;
        visibility.updateAfk(player, afk, false);
        if (afk != null && afk.messagesEnabled()) {
            if (!afk.deactivatedSubtitle().isEmpty()) {
                player.showTitle(Title.title(
                    Component.empty(),
                    MINI.deserialize(afk.deactivatedSubtitle()),
                    Title.Times.times(Duration.ZERO, Duration.ofSeconds(1), Duration.ofMillis(500))
                ));
            }
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.5f, 1.0f);
        }
    }

    private void tick() {
        NetworkSettings config = settings;
        long now = System.nanoTime();
        tick++;
        boolean sample = now - lastSample >= TimeUnit.SECONDS.toNanos(1);
        boolean latencySample = config.latency().enabled() && (config.latency().progressive()
            ? now - lastLatencySample >= TimeUnit.SECONDS.toNanos(15) : sample);
        if (latencySample) lastLatencySample = now;
        if (sample) {
            double elapsed = (now - lastSample) / 1_000_000_000.0;
            trafficMonitor.tickSecond(elapsed);
            pipeline.resetIntervalCounters();
            lastSample = now;
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            Session session = sessions.get(player.getUniqueId());
            if (session == null) continue;
            chunks.tick(player);
            if (chunkRate != null && session.throttleUntil > tick) {
                chunkRate.throttle(player, config.dynamic().reserve(),
                    config.dynamic().throttleLoadAndGenerate());
                throttledChunkTicks.increment();
            }
            if (latencySample) {
                if (config.latency().progressive()) reduceSendDistance(player, session, config.latency(), now);
                else adjustLatency(player, session, config.latency(), now);
            }
            long phase = tick + player.getEntityId();
            if (config.afk().enabled() && Math.floorMod(phase, config.afk().entityUpdateTicks()) == 0) {
                boolean idle = !session.spectating
                    && player.getGameMode() != GameMode.SPECTATOR
                    && now >= session.earliestAfk
                    && now - session.activity >= TimeUnit.SECONDS.toNanos(config.afk().seconds());
                if (idle) {
                    enterAfk(player, session, config.afk());
                } else {
                    exitAfk(player, session, config.afk());
                }
                visibility.updateAfk(player, config.afk(), idle);
            }
        }
    }

    private void adjustLatency(Player player, Session session, NetworkSettings.Latency cfg, long now) {
        int ping = player.getPing();
        if (session.appliedDistance == -1) {
            if (ping < cfg.high()) {
                session.highSince = 0;
                return;
            }
            if (session.highSince == 0) session.highSince = now;
            if (now - session.highSince >= TimeUnit.SECONDS.toNanos(cfg.seconds())) {
                int current = player.getSendViewDistance();
                if (current > cfg.distance()) {
                    session.oldDistance = sendDistance.override(player);
                    player.setSendViewDistance(cfg.distance());
                    session.appliedDistance = cfg.distance();
                    session.lowSince = 0;
                    latencyAdjustments.increment();
                }
            }
        } else if (ping <= cfg.low()) {
            if (session.lowSince == 0) session.lowSince = now;
            if (now - session.lowSince >= TimeUnit.SECONDS.toNanos(cfg.recoverySeconds())) restoreDistance(player, session);
        } else {
            session.lowSince = 0;
        }
    }

    private void reduceSendDistance(Player player, Session session, NetworkSettings.Latency cfg, long now) {
        if (player.getPing() < cfg.high()) {
            session.highSince = 0;
            return;
        }
        if (session.highSince == 0) {
            session.highSince = now;
            return;
        }
        if (now - session.highSince < TimeUnit.SECONDS.toNanos(cfg.seconds())) return;
        session.highSince = 0;

        int next;
        if (session.appliedDistance == -1) {
            int clientDistance = player.getClientViewDistance();
            int current = Math.min(clientDistance, player.getViewDistance());
            next = nextProgressiveDistance(current, cfg.distance());
            if (next < 0) return;
            session.oldDistance = sendDistance.override(player);
            session.clientDistanceBeforeLimit = clientDistance;
        } else {
            if (sendDistance.override(player) != session.appliedDistance) {
                clearDistanceState(session);
                return;
            }
            next = nextProgressiveDistance(player.getSendViewDistance(), cfg.distance());
            if (next < 0) return;
        }
        player.setSendViewDistance(next);
        session.appliedDistance = next;
        latencyAdjustments.increment();
        player.sendMessage("网络延迟持续偏高，已降低区块发送视距至 " + next + "。可在游戏选项中调整视距设置。");
    }

    static int nextProgressiveDistance(int current, int minDistance) {
        return current > minDistance ? current - 1 : -1;
    }

    private void restoreDistance(Player player, Session session) {
        if (sendDistance != null && session.appliedDistance != -1 && sendDistance.override(player) == session.appliedDistance) {
            player.setSendViewDistance(session.oldDistance);
        }
        clearDistanceState(session);
    }

    private static void clearDistanceState(Session session) {
        session.appliedDistance = -1;
        session.oldDistance = -1;
        session.clientDistanceBeforeLimit = 0;
        session.highSince = 0;
        session.lowSince = 0;
    }

    private final class LowestPackets extends PacketListenerAbstract {
        LowestPackets() {
            super(PacketListenerPriority.LOWEST);
        }

        @Override
        public void onPacketSend(PacketSendEvent event) {
            if (event.isCancelled() || event.getUser().getUUID() == null) return;
            NetworkSettings config = settings;
            Session session = sessions.get(event.getUser().getUUID());
            if (config == null || session == null) return;
            try {
                var idle = session.idlePosition;
                if (config.afk().enabled() && config.afk().limitedPacketEnabled()
                        && idle != null && AfkPackets.suppress(event, idle, config.afk().packets())) {
                    event.setCancelled(true);
                    return;
                }
                if (config.skipEmptyMovement()) {
                    var type = event.getPacketType();
                    if (config.esuZeroMovement()) {
                        if (suppressZeroMovement(event)) skippedMovementPackets.increment();
                    } else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE) {
                        var move = new WrapperPlayServerEntityRelativeMove(event);
                        recordMovement(event, session, move.getEntityId(), move.isOnGround(), null,
                            move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0);
                    } else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION) {
                        var move = new WrapperPlayServerEntityRelativeMoveAndRotation(event);
                        recordMovement(event, session, move.getEntityId(), move.isOnGround(),
                            new Rotation(move.getYaw(), move.getPitch()),
                            move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0);
                    } else if (type == PacketType.Play.Server.ENTITY_ROTATION) {
                        var move = new WrapperPlayServerEntityRotation(event);
                        recordMovement(event, session, move.getEntityId(), move.isOnGround(),
                            new Rotation(move.getYaw(), move.getPitch()), true);
                    } else if (type == PacketType.Play.Server.DESTROY_ENTITIES) {
                        for (int id : new WrapperPlayServerDestroyEntities(event).getEntityIds()) session.movement.remove(id);
                    } else if (type == PacketType.Play.Server.ENTITY_TELEPORT) {
                        session.movement.remove(new WrapperPlayServerEntityTeleport(event).getEntityId());
                    } else if (type == PacketType.Play.Server.ENTITY_POSITION_SYNC) {
                        session.movement.remove(new WrapperPlayServerEntityPositionSync(event).getId());
                    } else if (type == PacketType.Play.Server.RESPAWN) {
                        session.movement.clear();
                    }
                }
            } catch (RuntimeException e) {
                warnPacket(e);
            }
        }
    }

    private final class HighestPackets extends PacketListenerAbstract {
        HighestPackets() {
            super(PacketListenerPriority.HIGHEST);
        }

        @Override
        public void onPacketReceive(PacketReceiveEvent event) {
            var config = settings;
            if (config == null || event.isCancelled() || !(event.getPlayer() instanceof Player player)) return;
            try {
                if (event.getPacketType() == PacketType.Play.Client.CLIENT_SETTINGS
                        && config.latency().enabled() && config.latency().progressive()) {
                    UUID id = event.getUser().getUUID();
                    if (id == null) return;
                    Session session = sessions.get(id);
                    if (session == null || session.appliedDistance == -1) return;
                    int clientDistance = new WrapperPlayClientSettings(event).getViewDistance();
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (sessions.get(id) != session || !settings.latency().equals(config.latency())
                            || session.appliedDistance == -1 || !player.isOnline()) return;
                        if (config.latency().newViewDistanceToReset() && clientDistance == session.clientDistanceBeforeLimit) return;
                        if (sendDistance.override(player) == session.appliedDistance) player.setSendViewDistance(-1);
                        clearDistanceState(session);
                    });
                    return;
                }
                if (!config.chunks().enabled() || event.getPacketType() != PacketType.Play.Client.PLAYER_DIGGING) return;
                var packet = new WrapperPlayClientPlayerDigging(event);
                if (packet.getAction() != DiggingAction.START_DIGGING) return;
                var pos = packet.getBlockPosition();
                Runnable reveal = chunks.diggingReveal(player, pos.x, pos.y, pos.z);
                if (reveal != null) Bukkit.getScheduler().runTask(plugin, reveal);
            } catch (RuntimeException error) {
                warnPacket(error);
            }
        }

        @Override
        public void onPacketSend(PacketSendEvent event) {
            if (event.isCancelled() || event.getUser().getUUID() == null) return;
            NetworkSettings config = settings;
            Session session = sessions.get(event.getUser().getUUID());
            if (config == null || session == null) return;
            try {
                chunks.send(event);
                var type = event.getPacketType();
                if (config.chunks().enabled() && event.getPlayer() instanceof Player player) {
                    if (type == PacketType.Play.Server.PLAYER_POSITION_AND_LOOK && config.chunks().updateOnTeleport()) {
                        chunks.revealPositionAfterSend(event);
                    } else if (type == PacketType.Play.Server.DAMAGE_EVENT && config.chunks().updateOnNonEntityDamage()) {
                        var damage = new WrapperPlayServerDamageEvent(event);
                        if (damage.getSourceCauseId() == 0 && damage.getEntityId() == player.getEntityId()) {
                            chunks.revealPositionAfterSend(event);
                        }
                    }
                }
            } catch (RuntimeException e) {
                warnPacket(e);
            }
        }
    }

    private static boolean suppressZeroMovement(PacketSendEvent event) {
        var type = event.getPacketType();
        if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE) {
            var move = new WrapperPlayServerEntityRelativeMove(event);
            if (move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0) {
                event.setCancelled(true);
                return true;
            }
        } else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION) {
            var move = new WrapperPlayServerEntityRelativeMoveAndRotation(event);
            if (move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0
                    && move.getPitch() == 0 && move.getYaw() == 0) {
                event.setCancelled(true);
                return true;
            }
        } else if (type == PacketType.Play.Server.ENTITY_ROTATION) {
            var rotation = new WrapperPlayServerEntityRotation(event);
            if (rotation.getPitch() == 0 && rotation.getYaw() == 0) {
                event.setCancelled(true);
                return true;
            }
        }
        return false;
    }

    private void recordMovement(PacketSendEvent event, Session session, int id, boolean grounded,
                                Rotation rotation, boolean positionUnchanged) {
        var before = session.movement.get(id);
        if (positionUnchanged && before != null && before.grounded() == grounded
            && (rotation == null || rotation.equals(before.rotation()))) {
            event.setCancelled(true);
            skippedMovementPackets.increment();
            return;
        }
        session.movement.put(id, new MovementState(grounded, rotation == null && before != null ? before.rotation() : rotation));
    }

    private synchronized void warnPacket(RuntimeException error) {
        long now = System.nanoTime();
        if (nextPacketWarning != 0 && now - nextPacketWarning < 0) return;
        nextPacketWarning = now + TimeUnit.SECONDS.toNanos(30);
        plugin.getLogger().log(Level.WARNING, "处理网络优化数据包失败", error);
    }

    private final class NetworkCommand implements BasicCommand {
        @Override
        public void execute(CommandSourceStack source, String[] args) {
            CommandSender sender = source.getSender();
            if (args.length == 0) {
                sendUsage(sender);
                return;
            }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "reload" -> {
                    if (args.length != 1) {
                        sender.sendMessage("用法：/mlcnetwork reload");
                        return;
                    }
                    try {
                        reload();
                        sender.sendMessage("MLC 网络优化配置已重载。");
                    } catch (Exception e) {
                        sender.sendMessage("MLC 网络配置未能重载：" + e.getMessage());
                        plugin.getLogger().log(Level.WARNING, "mlc-network 配置重载失败", e);
                    }
                }
                case "stats" -> {
                    if (args.length != 1) {
                        sender.sendMessage("用法：/mlcnetwork stats");
                        return;
                    }
                    sendStats(sender);
                }
                case "monitor" -> handleMonitor(sender, args);
                case "analyser" -> handleAnalyser(sender, args);
                case "culling" -> handleCulling(sender, args);
                case "tracking" -> handleTracking(sender, args);
                default -> sendUsage(sender);
            }
        }

        @Override
        public Collection<String> suggest(CommandSourceStack source, String[] args) {
            if (args.length == 0) {
                return List.of("reload", "stats", "monitor", "analyser", "culling", "tracking");
            }
            if (args.length == 1) {
                return filterPrefix(List.of("reload", "stats", "monitor", "analyser", "culling", "tracking"), args[0]);
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            return switch (sub) {
                case "monitor" -> {
                    if (args.length == 2) yield filterPrefix(List.of("toggle", "enable", "disable"), args[1]);
                    if (args.length == 3) yield filterPrefix(List.of("bit", "byte"), args[2]);
                    yield List.of();
                }
                case "analyser" -> {
                    if (args.length == 2) yield filterPrefix(List.of("start", "stop", "reset", "view"), args[1]);
                    if (args[1].equalsIgnoreCase("view")) {
                        if (args.length == 3) yield filterPrefix(List.of("all", "server", "client"), args[2]);
                        if (args.length == 4) {
                            List<String> players = new ArrayList<>();
                            players.add("all");
                            for (Player p : Bukkit.getOnlinePlayers()) players.add(p.getName());
                            yield filterPrefix(players, args[3]);
                        }
                        if (args.length == 5) yield filterPrefix(List.of("7", "15", "30"), args[4]);
                    }
                    yield List.of();
                }
                case "culling" -> {
                    if (args.length == 2) yield filterPrefix(List.of("stats", "benchmark"), args[1]);
                    if (args.length == 3 && args[1].equalsIgnoreCase("benchmark")) yield filterPrefix(List.of("single"), args[2]);
                    yield List.of();
                }
                case "tracking" -> {
                    if (args.length == 2) yield filterPrefix(List.of("update", "spigot", "client", "interval"), args[1]);
                    if (args.length == 3 && args[1].equalsIgnoreCase("spigot")) {
                        yield filterPrefix(List.of("players", "animals", "monsters", "misc", "display", "other"), args[2]);
                    }
                    if (args.length == 3 && (args[1].equalsIgnoreCase("client") || args[1].equalsIgnoreCase("interval"))) {
                        List<String> names = Registry.ENTITY_TYPE.keyStream().map(NamespacedKey::getKey).toList();
                        yield filterPrefix(names, args[2]);
                    }
                    yield List.of();
                }
                default -> List.of();
            };
        }

        @Override
        public String permission() {
            return "mlc.network.admin";
        }
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage("用法：/mlcnetwork <reload|stats|monitor|analyser|culling|tracking>");
    }

    private void sendStats(CommandSender sender) {
        var chunkStats = chunks.stats();
        var cullStats = visibility.stats();
        long afkCount = sessions.values().stream().filter(s -> s.inAfk).count();
        sender.sendMessage("=== MLC 网络优化统计 ===");
        sender.sendMessage("区块压缩：已优化区块包 " + chunkStats.optimizedChunks()
            + "，已补发方块 " + chunkStats.revealedBlocks()
            + "，已补发完整区块 " + chunkStats.resentChunks());
        sender.sendMessage("实体剔除：当前隐藏 " + cullStats.hiddenEntities()
            + "，线程数 " + cullStats.threads()
            + "，算法 " + (cullStats.fastRaytrace() ? "FastStep" : "3D-DDA")
            + "，上轮耗时 " + cullStats.elapsedMs() + "ms / 间隔 " + cullStats.delayMs() + "ms");
        sender.sendMessage("AFK 省流：当前挂机玩家 " + afkCount + "，已拦截发包 " + AfkPackets.suppressedCount());
        sender.sendMessage("无效移动包跳过：" + skippedMovementPackets.sum()
            + " | 动态区块限流触发：" + throttledChunkTicks.sum()
            + " | 高延迟降距次数：" + latencyAdjustments.sum());
        if (trafficMonitor.isActive()) {
            sender.sendMessage("实时流量：出站 " + NetworkUtils.formatTraffic(trafficMonitor.lastOutgoingBytes(), true)
                + " (" + trafficMonitor.lastOutgoingPps() + " pps) | 入站 "
                + NetworkUtils.formatTraffic(trafficMonitor.lastIncomingBytes(), true)
                + " (" + trafficMonitor.lastIncomingPps() + " pps)");
        }
    }

    private void handleMonitor(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("该子命令仅限玩家在游戏内使用 ActionBar 查看。");
            return;
        }
        String mode = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "toggle";
        TrafficMonitor.Unit unit = TrafficMonitor.Unit.BIT;
        if (args.length >= 3) {
            if (args[2].equalsIgnoreCase("byte")) unit = TrafficMonitor.Unit.BYTE;
            else if (!args[2].equalsIgnoreCase("bit")) {
                sender.sendMessage("用法：/mlcnetwork monitor [toggle|enable|disable] [bit|byte]");
                return;
            }
        }
        switch (mode) {
            case "toggle" -> {
                boolean enabled = trafficMonitor.toggle(player.getUniqueId(), unit);
                pipeline.syncOnlinePlayers(Bukkit.getOnlinePlayers());
                sender.sendMessage(enabled ? "已开启实时流量监控。" : "已关闭实时流量监控。");
            }
            case "enable" -> {
                trafficMonitor.enable(player.getUniqueId(), unit);
                pipeline.syncOnlinePlayers(Bukkit.getOnlinePlayers());
                sender.sendMessage("已开启实时流量监控。");
            }
            case "disable" -> {
                trafficMonitor.disable(player.getUniqueId());
                pipeline.syncOnlinePlayers(Bukkit.getOnlinePlayers());
                sender.sendMessage("已关闭实时流量监控。");
            }
            default -> sender.sendMessage("用法：/mlcnetwork monitor [toggle|enable|disable] [bit|byte]");
        }
    }

    private void handleAnalyser(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("用法：/mlcnetwork analyser <start|stop|reset|view [all|server|client] [player|all] [limit]>");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                if (packetAnalyser.start()) {
                    pipeline.syncOnlinePlayers(Bukkit.getOnlinePlayers());
                    sender.sendMessage("已启动数据包分析器。");
                } else {
                    sender.sendMessage("数据包分析器已在运行中。");
                }
            }
            case "stop" -> {
                if (packetAnalyser.stop()) {
                    pipeline.syncOnlinePlayers(Bukkit.getOnlinePlayers());
                    sender.sendMessage("已停止数据包分析器。");
                } else {
                    sender.sendMessage("数据包分析器当前未运行。");
                }
            }
            case "reset" -> {
                packetAnalyser.reset();
                sender.sendMessage("已重置数据包分析器统计。");
            }
            case "view" -> {
                PacketSide side = null;
                if (args.length >= 3 && !args[2].equalsIgnoreCase("all")) {
                    if (args[2].equalsIgnoreCase("server")) side = PacketSide.SERVER;
                    else if (args[2].equalsIgnoreCase("client")) side = PacketSide.CLIENT;
                    else {
                        sender.sendMessage("未知方向：" + args[2] + "，可选 all / server / client");
                        return;
                    }
                }
                UUID playerFilter = null;
                if (args.length >= 4 && !args[3].equalsIgnoreCase("all")) {
                    Player target = Bukkit.getPlayerExact(args[3]);
                    if (target == null) {
                        sender.sendMessage("未找到在线玩家：" + args[3]);
                        return;
                    }
                    playerFilter = target.getUniqueId();
                }
                int limit = 7;
                if (args.length >= 5) {
                    try {
                        limit = Math.max(1, Math.min(100, Integer.parseInt(args[4])));
                    } catch (NumberFormatException ignored) {
                        sender.sendMessage("limit 必须是正整数。");
                        return;
                    }
                }
                for (Component line : packetAnalyser.formatView(side, playerFilter, limit)) {
                    sender.sendMessage(line);
                }
            }
            default -> sender.sendMessage("用法：/mlcnetwork analyser <start|stop|reset|view [all|server|client] [player|all] [limit]>");
        }
    }

    private void handleCulling(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("用法：/mlcnetwork culling <stats|benchmark [single]>");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "stats" -> {
                var stats = visibility.stats();
                sender.sendMessage("实体剔除统计：上轮耗时 " + stats.elapsedMs() + "ms，等待间隔 " + stats.delayMs()
                    + "ms，当前隐藏实体 " + stats.hiddenEntities() + "，工作线程 " + stats.threads()
                    + "，射线模式 " + (stats.fastRaytrace() ? "fast-raytrace" : "3d-dda"));
            }
            case "benchmark" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("benchmark 仅支持在线玩家执行（需要读取所在位置与世界）。");
                    return;
                }
                boolean single = args.length >= 3 && args[2].equalsIgnoreCase("single");
                visibility.runBenchmark(player, single);
            }
            default -> sender.sendMessage("用法：/mlcnetwork culling <stats|benchmark [single]>");
        }
    }

    private void handleTracking(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("用法：/mlcnetwork tracking <update|spigot <type> [range]|client <entityType>|interval <entityType>>");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "update" -> {
                if (tracking == null) {
                    sender.sendMessage("entity-tracking 当前未启用。");
                    return;
                }
                int count = tracking.updateAllTrackedEntities(settings.tracking());
                sender.sendMessage("已刷新 " + count + " 个已追踪实体的追踪范围与更新间隔。");
            }
            case "spigot" -> {
                if (args.length < 3) {
                    sender.sendMessage("用法：/mlcnetwork tracking spigot <players|animals|monsters|misc|display|other> [range]");
                    return;
                }
                ServerTracking.SpigotTrackingType type;
                try {
                    type = ServerTracking.SpigotTrackingType.valueOf(args[2].toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    sender.sendMessage("未知追踪分类：" + args[2]);
                    return;
                }
                if (args.length == 3) {
                    ServerTracking.getSpigotTrackingRanges(type).forEach((world, val) ->
                        sender.sendMessage("世界 " + world + " 的 " + type.name().toLowerCase(Locale.ROOT) + " 追踪距离：" + val + " 格"));
                } else {
                    if (tracking == null) {
                        sender.sendMessage("entity-tracking 当前未启用，无法保存并修改运行时追踪距离。");
                        return;
                    }
                    int value;
                    try {
                        value = Integer.parseInt(args[3]);
                    } catch (NumberFormatException ignored) {
                        sender.sendMessage("range 必须是整数。");
                        return;
                    }
                    tracking.setSpigotTrackingRange(type, value);
                    sender.sendMessage("已将所有世界的 " + type.name().toLowerCase(Locale.ROOT)
                        + " 追踪距离设为 " + value + " 格，请执行 /mlcnetwork tracking update 使已生成实体生效。");
                }
            }
            case "client", "interval" -> {
                if (args.length < 3) {
                    sender.sendMessage("用法：/mlcnetwork tracking " + args[1] + " <entityType>");
                    return;
                }
                NamespacedKey key = NamespacedKey.fromString(args[2]);
                EntityType entityType = key == null ? null : Registry.ENTITY_TYPE.get(key);
                if (entityType == null) {
                    sender.sendMessage("未知实体类型：" + args[2]);
                    return;
                }
                if (args[1].equalsIgnoreCase("client")) {
                    sender.sendMessage(key + " 的 clientTrackingRange："
                        + ServerTracking.getClientTrackingRange(entityType) + " 区块");
                } else {
                    sender.sendMessage(key + " 的 updateInterval："
                        + ServerTracking.getUpdateInterval(entityType) + " 游戏刻");
                }
            }
            default -> sender.sendMessage("用法：/mlcnetwork tracking <update|spigot <type> [range]|client <entityType>|interval <entityType>>");
        }
    }

    private static List<String> filterPrefix(List<String> values, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return values.stream().filter(v -> v.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }

    @Override
    public void close() {
        if (portals != null) portals.close();
        if (loop == null) return;
        loop.cancel();
        loop = null;
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(visibility);
        PacketEvents.getAPI().getEventManager().unregisterListener(lowestPackets);
        PacketEvents.getAPI().getEventManager().unregisterListener(highestPackets);
        packetAnalyser.stop();
        trafficMonitor.clearViewers();
        trafficMonitor.setForceRecord(false);
        pipeline.close();
        if (tracking != null) tracking.restore();
        for (Player player : Bukkit.getOnlinePlayers()) {
            visibility.restore(player);
            chunks.restore(player);
            Session session = sessions.get(player.getUniqueId());
            if (session != null) restoreDistance(player, session);
        }
        sessions.clear();
        visibility.close();
    }
}
