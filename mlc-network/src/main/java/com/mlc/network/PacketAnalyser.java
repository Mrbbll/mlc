package com.mlc.network;

import com.github.retrooper.packetevents.protocol.PacketSide;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

final class PacketAnalyser {
    private static final UUID UNKNOWN_PLAYER = new UUID(0L, 0L);

    private volatile boolean running;
    private volatile long startTimeMs;
    private volatile long stopTimeMs;

    private final ConcurrentHashMap<PacketTypeCommon, ConcurrentHashMap<UUID, Stats>> records = new ConcurrentHashMap<>();

    private static final class Stats {
        final LongAdder count = new LongAdder();
        final LongAdder uncompressed = new LongAdder();
        final LongAdder compressed = new LongAdder();
        final LongAdder wireFrame = new LongAdder();

        void add(int uncompressedSize, int compressedSize) {
            count.increment();
            uncompressed.add(Math.max(0, uncompressedSize));
            compressed.add(Math.max(0, compressedSize));
            wireFrame.add(NetworkUtils.estimateWireFrameBytes(Math.max(0, compressedSize), NetworkUtils.EstimatorOptions.DEFAULT));
        }
    }

    record Summary(PacketTypeCommon packetType, long count, long uncompressedBytes, long compressedBytes, long wireFrameBytes) {}

    boolean start() {
        if (running) return false;
        reset();
        running = true;
        return true;
    }

    boolean stop() {
        if (!running) return false;
        running = false;
        stopTimeMs = System.currentTimeMillis();
        return true;
    }

    void reset() {
        startTimeMs = System.currentTimeMillis();
        stopTimeMs = startTimeMs;
        records.clear();
    }

    boolean isRunning() {
        return running;
    }

    long elapsedMillis() {
        if (startTimeMs == 0L) return 0L;
        return (running ? System.currentTimeMillis() : stopTimeMs) - startTimeMs;
    }

    void record(UUID playerId, PacketTypeCommon packetType, int uncompressedSize, int compressedSize) {
        if (!running || packetType == null) return;
        UUID key = playerId != null ? playerId : UNKNOWN_PLAYER;
        records.computeIfAbsent(packetType, ignored -> new ConcurrentHashMap<>())
            .computeIfAbsent(key, ignored -> new Stats())
            .add(uncompressedSize, compressedSize);
    }

    List<Summary> summarize(PacketSide sideFilter, UUID playerFilter, int limit) {
        List<Summary> list = new ArrayList<>();
        for (var entry : records.entrySet()) {
            PacketTypeCommon type = entry.getKey();
            if (sideFilter != null && type.getSide() != sideFilter) continue;
            long count = 0;
            long uncompressed = 0;
            long compressed = 0;
            long wire = 0;
            Map<UUID, Stats> byPlayer = entry.getValue();
            if (playerFilter != null) {
                Stats stats = byPlayer.get(playerFilter);
                if (stats == null) continue;
                count = stats.count.sum();
                uncompressed = stats.uncompressed.sum();
                compressed = stats.compressed.sum();
                wire = stats.wireFrame.sum();
            } else {
                for (Stats stats : byPlayer.values()) {
                    count += stats.count.sum();
                    uncompressed += stats.uncompressed.sum();
                    compressed += stats.compressed.sum();
                    wire += stats.wireFrame.sum();
                }
            }
            if (count > 0) {
                list.add(new Summary(type, count, uncompressed, compressed, wire));
            }
        }
        list.sort(Comparator.comparingLong(Summary::wireFrameBytes).reversed());
        if (limit > 0 && list.size() > limit) {
            return list.subList(0, limit);
        }
        return list;
    }

    List<Component> formatView(PacketSide sideFilter, UUID playerFilter, int limit) {
        List<Summary> entries = summarize(sideFilter, playerFilter, limit);
        if (entries.isEmpty()) {
            return List.of(Component.text("暂无抓包分析数据。", NamedTextColor.YELLOW));
        }
        List<Component> lines = new ArrayList<>(entries.size() + 2);
        lines.add(Component.text("[数据包类型] [数量]: [压缩后大小] / [未压缩大小]", NamedTextColor.GOLD));
        for (Summary item : entries) {
            String uncompressedStr = NetworkUtils.formatBytes(item.uncompressedBytes());
            String compressedStr = NetworkUtils.formatBytes(item.compressedBytes());
            String wireStr = NetworkUtils.formatBytes(item.wireFrameBytes());
            Component hover = Component.text()
                .append(Component.text("未压缩大小: " + uncompressedStr, NamedTextColor.GRAY))
                .appendNewline()
                .append(Component.text("压缩后大小: " + compressedStr, NamedTextColor.AQUA))
                .appendNewline()
                .append(Component.text("估算以太网帧大小: " + wireStr, NamedTextColor.LIGHT_PURPLE))
                .build();
            Component line = Component.text()
                .append(Component.text(item.packetType().getName().toLowerCase(Locale.ROOT), NamedTextColor.YELLOW))
                .append(Component.text(" x" + item.count(), NamedTextColor.WHITE))
                .append(Component.text(": ", NamedTextColor.GRAY))
                .append(Component.text(compressedStr, NamedTextColor.AQUA))
                .append(Component.text(" / ", NamedTextColor.GRAY))
                .append(Component.text(uncompressedStr, NamedTextColor.DARK_AQUA))
                .hoverEvent(HoverEvent.showText(hover))
                .build();
            lines.add(line);
        }
        long seconds = Math.max(0L, elapsedMillis() / 1000L);
        lines.add(Component.text("分析器已运行 " + seconds + " 秒。", NamedTextColor.GRAY));
        return lines;
    }
}
