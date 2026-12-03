package com.mlc.network;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientSettings;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDamageEvent;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMoveAndRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.configuration.GlobalConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class NetworkModule implements Listener, AutoCloseable {
    private static final String ESU_CHUNK_CHANNEL = "esu:dynamic_chunk_send_rate_limit";
    private final JavaPlugin plugin;
    private final File file;
    private final ChunkOptimizer chunks = new ChunkOptimizer();
    private final EntityVisibility visibility;
    private final OutboundMeter meter = new OutboundMeter();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private volatile NetworkSettings settings;
    private ServerTracking tracking;
    private ServerTracking.ChunkRate chunkRate;
    private ServerTracking.SendDistance sendDistance;
    private BukkitTask loop;
    private boolean velocityChunkChannel;
    private long tick;
    private long lastSample;
    private long lastLatencySample;
    private long nextPacketWarning;
    private final PacketListenerAbstract packets = new Packets();

    private static final class Session {
        long activity = System.nanoTime();
        long highSince;
        long lowSince;
        int oldDistance = -1;
        volatile int appliedDistance = -1;
        int clientDistanceBeforeLimit;
        long throttleUntil;
        volatile AfkPackets.Position idlePosition;
        final Map<Integer, MovementState> movement = new ConcurrentHashMap<>();
    }

    private record Rotation(float yaw, float pitch) {}
    private record MovementState(boolean grounded, Rotation rotation) {}

    public NetworkModule(JavaPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "mlc-network.yml");
        visibility = new EntityVisibility(plugin);
    }

    public void start() {
        if (!file.isFile()) plugin.saveResource(file.getName(), false);
        plugin.registerCommand("mlcnetwork", "管理网络优化", new BasicCommand() {
            @Override
            public void execute(CommandSourceStack source, String[] args) {
                var sender = source.getSender();
                if (args.length == 1 && args[0].equalsIgnoreCase("stats")) {
                    var stats = chunks.stats();
                    sender.sendMessage("网络优化统计：已优化区块包 " + stats.optimizedChunks()
                        + "，已补发方块 " + stats.revealedBlocks() + "，已补发完整区块 " + stats.resentChunks());
                    return;
                }
                if (args.length != 1 || !args[0].equalsIgnoreCase("reload")) {
                    sender.sendMessage("用法：/mlcnetwork <reload|stats>");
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

            @Override
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length > 1) return List.of();
                String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
                return List.of("reload", "stats").stream().filter(value -> value.startsWith(prefix)).toList();
            }

            @Override
            public String permission() {
                return "mlc.network.admin";
            }
        });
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
        // Resolve version-specific APIs before changing live settings.
        ServerTracking nextTracking = next.tracking().enabled() ? new ServerTracking() : null;
        ServerTracking.ChunkRate nextRate = next.dynamic().enabled() ? new ServerTracking.ChunkRate() : null;
        boolean nextVelocity = nextRate != null && next.dynamic().velocity();
        if (nextVelocity && !GlobalConfiguration.get().proxies.velocity.enabled) {
            throw new IllegalArgumentException("dynamic-chunks.velocity-esu 需要启用 Paper 的 Velocity 转发");
        }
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
        configureVelocityChunkChannel(nextVelocity);

        NetworkSettings previous = settings;
        chunks.configure(next.chunks());
        visibility.configure(next.culling());
        settings = next;
        if (previous != null && !previous.dynamic().equals(next.dynamic())) {
            meter.close();
        }
        lastSample = System.nanoTime();
        lastLatencySample = lastSample - TimeUnit.SECONDS.toNanos(15);
        if (next.dynamic().enabled()) meter.sample();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Session session = sessions.get(player.getUniqueId());
            if (session == null) continue;
            if (previous != null && previous.chunks().enabled() && !next.chunks().enabled()) chunks.restore(player);
            if (previous != null && (!previous.culling().equals(next.culling()) || !previous.afk().equals(next.afk()))) {
                visibility.restore(player);
                session.idlePosition = null;
            }
            if (previous != null && !previous.latency().equals(next.latency())) restoreDistance(player, session);
            if (!next.skipEmptyMovement() || next.esuZeroMovement()
                    || previous != null && previous.esuZeroMovement()) session.movement.clear();
            session.throttleUntil = 0;
        }
        sendDistance = nextDistance;
        if (loop == null) {
            Bukkit.getPluginManager().registerEvents(this, plugin);
            for (Player player : Bukkit.getOnlinePlayers()) add(player);
            PacketEvents.getAPI().getEventManager().registerListener(packets);
            loop = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
        }
    }

    private void configureVelocityChunkChannel(boolean enable) {
        if (velocityChunkChannel == enable) return;
        var messenger = Bukkit.getMessenger();
        if (enable) {
            messenger.registerIncomingPluginChannel(plugin, ESU_CHUNK_CHANNEL, (channel, player, payload) -> {
                if (!velocityChunkChannel || payload.length != 0) return;
                Session session = sessions.get(player.getUniqueId());
                if (session != null) session.throttleUntil = Math.max(session.throttleUntil, tick + 10);
            });
        } else {
            messenger.unregisterIncomingPluginChannel(plugin, ESU_CHUNK_CHANNEL);
        }
        velocityChunkChannel = enable;
    }

    private static void applyTracking(ServerTracking adapter, NetworkSettings.Tracking config) {
        if (adapter == null) return;
        adapter.applyTypes(config);
        for (var world : Bukkit.getWorlds()) for (var entity : world.getEntities()) adapter.apply(entity, config);
    }

    private void add(Player player) {
        sessions.put(player.getUniqueId(), new Session());
        chunks.add(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent event) {
        add(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        visibility.restore(player);
        Session session = sessions.remove(player.getUniqueId());
        if (session != null) restoreDistance(player, session);
        meter.remove(player.getUniqueId());
        chunks.remove(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void changedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        visibility.restore(player);
        chunks.add(player);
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

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        if (event.hasChangedPosition() || event.hasChangedOrientation()) active(event.getPlayer());
        var config = settings.chunks();
        if (!config.enabled() || !config.lavaPool() || !event.hasChangedBlock()) return;
        Location to = event.getTo();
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
    public void teleport(PlayerTeleportEvent event) {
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
        if (session.idlePosition != null) {
            session.idlePosition = null;
            visibility.restore(player);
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
            if (chunkRate != null && !config.dynamic().velocity()) {
                var rates = meter.sample();
                double elapsed = (now - lastSample) / 1_000_000_000.0;
                if (rates.values().stream().mapToLong(Long::longValue).sum() / elapsed >= config.dynamic().totalBytes()) {
                    rates.forEach((id, bytes) -> {
                        Session session = sessions.get(id);
                        if (session != null && bytes / elapsed >= config.dynamic().playerBytes()) {
                            session.throttleUntil = tick + config.dynamic().ticks();
                        }
                    });
                }
            }
            lastSample = now;
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            Session session = sessions.get(player.getUniqueId());
            if (session == null) continue;
            chunks.tick(player);
            if (chunkRate != null) {
                if (!config.dynamic().velocity()) meter.attach(player);
                if (session.throttleUntil > tick) {
                    chunkRate.throttle(player, config.dynamic().velocity() ? 24 : config.dynamic().reserve(),
                        config.dynamic().velocity());
                }
            }
            if (latencySample) {
                if (config.latency().progressive()) reduceSendDistance(player, session, config.latency(), now);
                else adjustLatency(player, session, config.latency(), now);
            }
            long phase = tick + player.getEntityId();
            int updatesPerSecond = config.culling().updatesPerSecond();
            boolean cullDue = config.culling().enabled() && (updatesPerSecond == 0
                ? Math.floorMod(phase, config.culling().period()) == 0
                : Math.floorMod(phase * updatesPerSecond, 20) < updatesPerSecond);
            boolean afkDue = config.afk().enabled() && Math.floorMod(phase, config.afk().entityUpdateTicks()) == 0;
            if (cullDue || afkDue) {
                boolean idle = config.afk().enabled() && player.getGameMode() != GameMode.SPECTATOR
                    && now - session.activity >= TimeUnit.SECONDS.toNanos(config.afk().seconds());
                if (idle) {
                    Location pos = player.getLocation();
                    session.idlePosition = new AfkPackets.Position(((CraftWorld) pos.getWorld()).getHandle(),
                        pos.getX(), pos.getY(), pos.getZ());
                } else {
                    session.idlePosition = null;
                }
                visibility.update(player, config.culling(), config.afk(), idle, cullDue);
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
            if (current <= 2) return;
            session.oldDistance = sendDistance.override(player);
            session.clientDistanceBeforeLimit = clientDistance;
            next = current - 1;
        } else {
            if (sendDistance.override(player) != session.appliedDistance) {
                clearDistanceState(session);
                return;
            }
            if (player.getSendViewDistance() <= cfg.distance()) return;
            next = player.getSendViewDistance() - 1;
        }
        player.setSendViewDistance(next);
        session.appliedDistance = next;
        player.sendMessage("网络延迟持续偏高，已降低区块发送视距。可在游戏选项中调整视距设置。");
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

    private final class Packets extends PacketListenerAbstract {
        Packets() {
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
                var idle = session.idlePosition;
                if (config.afk().enabled() && idle != null && AfkPackets.suppress(event, idle, config.afk().packets())) {
                    event.setCancelled(true);
                    return;
                }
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
                if (config.skipEmptyMovement()) {
                    if (config.esuZeroMovement()) {
                        suppressZeroMovement(event);
                    } else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE) {
                        var move = new WrapperPlayServerEntityRelativeMove(event);
                        recordMovement(event, session, move.getEntityId(), move.isOnGround(), null,
                            move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0);
                    } else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION) {
                        var move = new WrapperPlayServerEntityRelativeMoveAndRotation(event);
                        recordMovement(event, session, move.getEntityId(), move.isOnGround(), new Rotation(move.getYaw(), move.getPitch()),
                            move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0);
                    } else if (type == PacketType.Play.Server.ENTITY_ROTATION) {
                        var move = new WrapperPlayServerEntityRotation(event);
                        recordMovement(event, session, move.getEntityId(), move.isOnGround(), new Rotation(move.getYaw(), move.getPitch()), true);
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

    private static void suppressZeroMovement(PacketSendEvent event) {
        var type = event.getPacketType();
        if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE) {
            var move = new WrapperPlayServerEntityRelativeMove(event);
            if (move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0) event.setCancelled(true);
        } else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION) {
            var move = new WrapperPlayServerEntityRelativeMoveAndRotation(event);
            if (move.getDeltaX() == 0 && move.getDeltaY() == 0 && move.getDeltaZ() == 0
                    && move.getPitch() == 0 && move.getYaw() == 0) event.setCancelled(true);
        } else if (type == PacketType.Play.Server.ENTITY_ROTATION) {
            var rotation = new WrapperPlayServerEntityRotation(event);
            if (rotation.getPitch() == 0 && rotation.getYaw() == 0) event.setCancelled(true);
        }
    }

    private static void recordMovement(PacketSendEvent event, Session session, int id, boolean grounded,
                                       Rotation rotation, boolean positionUnchanged) {
        var before = session.movement.get(id);
        if (positionUnchanged && before != null && before.grounded() == grounded
            && (rotation == null || rotation.equals(before.rotation()))) {
            event.setCancelled(true);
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

    @Override
    public void close() {
        if (loop == null) return;
        loop.cancel();
        loop = null;
        HandlerList.unregisterAll(this);
        PacketEvents.getAPI().getEventManager().unregisterListener(packets);
        configureVelocityChunkChannel(false);
        meter.close();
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
