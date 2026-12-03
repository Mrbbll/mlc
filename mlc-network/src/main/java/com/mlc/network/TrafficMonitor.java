package com.mlc.network;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

final class TrafficMonitor {
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    enum Unit {
        BIT,
        BYTE
    }

    private final Map<UUID, Unit> viewers = new ConcurrentHashMap<>();
    private final AtomicInteger forceRun = new AtomicInteger();

    private final AtomicLong outgoingBytes = new AtomicLong();
    private final AtomicLong outgoingPps = new AtomicLong();
    private final AtomicLong incomingBytes = new AtomicLong();
    private final AtomicLong incomingPps = new AtomicLong();

    private volatile NetworkSettings.TrafficMonitor settings = NetworkSettings.TrafficMonitor.DEFAULT;
    private volatile long lastOutgoingBytes;
    private volatile long lastOutgoingPps;
    private volatile long lastIncomingBytes;
    private volatile long lastIncomingPps;

    void configure(NetworkSettings.TrafficMonitor settings) {
        this.settings = settings != null ? settings : NetworkSettings.TrafficMonitor.DEFAULT;
    }

    void setForceRecord(boolean enabled) {
        forceRun.set(enabled ? 1 : 0);
    }

    boolean isActive() {
        return !viewers.isEmpty() || forceRun.get() > 0;
    }

    boolean hasViewers() {
        return !viewers.isEmpty();
    }

    boolean isViewing(UUID playerId) {
        return viewers.containsKey(playerId);
    }

    void enable(UUID playerId, Unit unit) {
        viewers.put(playerId, unit == null ? Unit.BIT : unit);
    }

    void disable(UUID playerId) {
        viewers.remove(playerId);
        Player player = Bukkit.getPlayer(playerId);
        if (player != null && player.isOnline()) {
            player.sendActionBar(Component.empty());
        }
    }

    boolean toggle(UUID playerId, Unit unit) {
        if (viewers.containsKey(playerId)) {
            disable(playerId);
            return false;
        }
        enable(playerId, unit);
        return true;
    }

    void remove(UUID playerId) {
        viewers.remove(playerId);
    }

    void clearViewers() {
        for (UUID id : viewers.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                player.sendActionBar(Component.empty());
            }
        }
        viewers.clear();
    }

    void onOutboundFlush(int totalBufferSize) {
        if (totalBufferSize <= 0) return;
        NetworkSettings.TrafficMonitor cfg = this.settings;
        outgoingPps.addAndGet(NetworkUtils.estimatePackets(totalBufferSize));
        outgoingBytes.addAndGet(NetworkUtils.estimateWireFrameBytes(totalBufferSize, cfg.estimatorOptions()));
        incomingPps.incrementAndGet();
        incomingBytes.addAndGet(cfg.ackPacketLength());
    }

    void onInboundPacket(int size) {
        if (size <= 0) return;
        NetworkSettings.TrafficMonitor cfg = this.settings;
        incomingPps.addAndGet(NetworkUtils.estimatePackets(size));
        incomingBytes.addAndGet(NetworkUtils.estimateWireFrameBytes(size, cfg.estimatorOptions()));
        outgoingPps.incrementAndGet();
        outgoingBytes.addAndGet(cfg.ackPacketLength());
    }

    void tickSecond(double elapsedSeconds) {
        double scale = elapsedSeconds > 0.0 ? 1.0 / elapsedSeconds : 1.0;
        NetworkSettings.TrafficMonitor cfg = this.settings;
        long bytesO = Math.round(outgoingBytes.getAndSet(0) * scale);
        long ppsO = Math.round(outgoingPps.getAndSet(0) * cfg.outgoingPpsMultiplier() * scale);
        long bytesI = Math.round(incomingBytes.getAndSet(0) * scale);
        long ppsI = Math.round(incomingPps.getAndSet(0) * cfg.incomingPpsMultiplier() * scale);

        lastOutgoingBytes = bytesO;
        lastOutgoingPps = ppsO;
        lastIncomingBytes = bytesI;
        lastIncomingPps = ppsI;

        if (viewers.isEmpty()) return;
        Component bitMessage = null;
        Component byteMessage = null;
        for (var entry : viewers.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || !player.isOnline()) {
                viewers.remove(entry.getKey());
                continue;
            }
            if (entry.getValue() == Unit.BIT) {
                if (bitMessage == null) bitMessage = formatBar(bytesO, ppsO, bytesI, ppsI, true);
                player.sendActionBar(bitMessage);
            } else {
                if (byteMessage == null) byteMessage = formatBar(bytesO, ppsO, bytesI, ppsI, false);
                player.sendActionBar(byteMessage);
            }
        }
    }

    long lastOutgoingBytes() {
        return lastOutgoingBytes;
    }

    long lastOutgoingPps() {
        return lastOutgoingPps;
    }

    long lastIncomingBytes() {
        return lastIncomingBytes;
    }

    long lastIncomingPps() {
        return lastIncomingPps;
    }

    private static Component formatBar(long bytesO, long ppsO, long bytesI, long ppsI, boolean bits) {
        String out = NetworkUtils.formatTraffic(bytesO, bits);
        String in = NetworkUtils.formatTraffic(bytesI, bits);
        return MINI.deserialize(
            "<gold><b>MLC</b></gold> <gray>流量监控 -</gray> "
                + "<#BF71FF>⬆</#BF71FF> <white>" + out + "  " + ppsO + "pps</white>  <gray>|</gray>  "
                + "<#6AFFF3>⬇</#6AFFF3> <white>" + in + "  " + ppsI + "pps</white>"
        );
    }
}
