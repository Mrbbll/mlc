package com.mlc.network;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.netty.buffer.ByteBufHelper;
import com.github.retrooper.packetevents.protocol.PacketSide;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.User;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.HandlerNames;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class NetworkPipeline {
    private static final String ENC_PRE = "mlc-net-enc-pre";
    private static final String ENC_FIN = "mlc-net-enc-fin";
    private static final String DEC_PRE = "mlc-net-dec-pre";
    private static final String DEC_FIN = "mlc-net-dec-fin";

    @FunctionalInterface
    interface SpikeThrottleCallback {
        boolean onPlayerTraffic(UUID playerId, long playerIntervalBytes);
    }

    private static final class ChannelEntry {
        final UUID playerId;
        final User user;
        final Channel channel;
        final AtomicLong playerBytes = new AtomicLong();
        volatile PacketTypeCommon outboundType;
        volatile int outboundUncompressed = -1;
        volatile int outboundBufferSize;
        volatile int inboundCompressed = -1;

        ChannelEntry(UUID playerId, User user, Channel channel) {
            this.playerId = playerId;
            this.user = user;
            this.channel = channel;
        }
    }

    private final TrafficMonitor trafficMonitor;
    private final PacketAnalyser analyser;
    private final Map<UUID, ChannelEntry> entries = new ConcurrentHashMap<>();
    private volatile SpikeThrottleCallback spikeCallback;
    private volatile boolean dynamicEnabled;

    NetworkPipeline(TrafficMonitor trafficMonitor, PacketAnalyser analyser) {
        this.trafficMonitor = trafficMonitor;
        this.analyser = analyser;
    }

    void configure(boolean dynamicEnabled, SpikeThrottleCallback spikeCallback) {
        this.dynamicEnabled = dynamicEnabled;
        this.spikeCallback = spikeCallback;
    }

    void syncOnlinePlayers(Iterable<? extends Player> players) {
        boolean needActive = dynamicEnabled || trafficMonitor.isActive() || analyser.isRunning();
        if (!needActive) {
            close();
            return;
        }
        for (Player player : players) {
            attach(player);
        }
    }

    void attach(Player player) {
        if (!dynamicEnabled && !trafficMonitor.isActive() && !analyser.isRunning()) return;
        UUID id = player.getUniqueId();
        if (entries.containsKey(id)) return;
        User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
        if (user == null || !(user.getChannel() instanceof Channel channel)) return;

        ChannelEntry entry = new ChannelEntry(id, user, channel);
        if (entries.putIfAbsent(id, entry) != null) return;

        channel.eventLoop().execute(() -> {
            if (!channel.isActive() || entries.get(id) != entry) return;
            inject(channel, entry);
        });
    }

    void remove(UUID playerId) {
        ChannelEntry entry = entries.remove(playerId);
        if (entry == null) return;
        Channel channel = entry.channel;
        channel.eventLoop().execute(() -> uninject(channel));
    }

    void resetIntervalCounters() {
        for (ChannelEntry entry : entries.values()) {
            entry.playerBytes.set(0L);
        }
    }

    void close() {
        for (UUID id : entries.keySet().toArray(UUID[]::new)) {
            remove(id);
        }
    }

    private void inject(Channel channel, ChannelEntry entry) {
        ChannelPipeline pipeline = channel.pipeline();
        if (pipeline.get(ENC_FIN) == null) {
            pipeline.addFirst(ENC_FIN, new FinEncoder(entry));
        }
        if (pipeline.get(ENC_PRE) == null) {
            try {
                if (pipeline.get(HandlerNames.COMPRESS) != null) {
                    pipeline.addAfter(HandlerNames.COMPRESS, ENC_PRE, new PreEncoder(entry));
                } else if (pipeline.get(HandlerNames.PREPENDER) != null) {
                    pipeline.addAfter(HandlerNames.PREPENDER, ENC_PRE, new PreEncoder(entry));
                } else if (pipeline.get(HandlerNames.ENCODER) != null) {
                    pipeline.addBefore(HandlerNames.ENCODER, ENC_PRE, new PreEncoder(entry));
                }
            } catch (NoSuchElementException | IllegalArgumentException ignored) {
                // Pipeline changed concurrently during login/configuration transition.
            }
        }
        if (pipeline.get(DEC_PRE) == null) {
            try {
                if (pipeline.get(HandlerNames.SPLITTER) != null) {
                    pipeline.addAfter(HandlerNames.SPLITTER, DEC_PRE, new PreDecoder(entry));
                } else {
                    pipeline.addFirst(DEC_PRE, new PreDecoder(entry));
                }
            } catch (NoSuchElementException | IllegalArgumentException ignored) {
            }
        }
        if (pipeline.get(DEC_FIN) == null) {
            try {
                if (pipeline.get(HandlerNames.DECODER) != null) {
                    pipeline.addBefore(HandlerNames.DECODER, DEC_FIN, new FinDecoder(entry));
                }
            } catch (NoSuchElementException | IllegalArgumentException ignored) {
            }
        }
    }

    private static void uninject(Channel channel) {
        ChannelPipeline pipeline = channel.pipeline();
        removeHandler(pipeline, ENC_PRE);
        removeHandler(pipeline, ENC_FIN);
        removeHandler(pipeline, DEC_PRE);
        removeHandler(pipeline, DEC_FIN);
    }

    private static void removeHandler(ChannelPipeline pipeline, String name) {
        try {
            if (pipeline.get(name) != null) {
                pipeline.remove(name);
            }
        } catch (NoSuchElementException ignored) {
        }
    }

    private PacketTypeCommon peekPacketType(PacketSide side, User user, ByteBuf buf) {
        try {
            int readerIndex = buf.readerIndex();
            int packetId = ByteBufHelper.readVarInt(buf);
            buf.readerIndex(readerIndex);
            var state = side == PacketSide.SERVER ? user.getEncoderState() : user.getDecoderState();
            return PacketType.getById(side, state, user.getClientVersion(), packetId);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private final class PreEncoder extends ChannelOutboundHandlerAdapter {
        private final ChannelEntry entry;

        PreEncoder(ChannelEntry entry) {
            this.entry = entry;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
            if (analyser.isRunning() && msg instanceof ByteBuf buf && buf.isReadable()) {
                entry.outboundUncompressed = buf.readableBytes();
                entry.outboundType = peekPacketType(PacketSide.SERVER, entry.user, buf);
            } else {
                entry.outboundUncompressed = -1;
                entry.outboundType = null;
            }
            ctx.write(msg, promise);
        }
    }

    private final class FinEncoder extends ChannelOutboundHandlerAdapter {
        private final ChannelEntry entry;

        FinEncoder(ChannelEntry entry) {
            this.entry = entry;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
            if (msg instanceof ByteBuf buf) {
                int size = buf.readableBytes();
                if (size > 0) {
                    if (trafficMonitor.isActive()) {
                        entry.outboundBufferSize += size;
                    }
                    if (analyser.isRunning()) {
                        PacketTypeCommon type = entry.outboundType;
                        if (type != null) {
                            analyser.record(entry.playerId, type, entry.outboundUncompressed, size);
                        }
                    }
                    if (dynamicEnabled) {
                        long accumulated = entry.playerBytes.addAndGet(size + (46 / 3));
                        SpikeThrottleCallback callback = spikeCallback;
                        if (callback != null && callback.onPlayerTraffic(entry.playerId, accumulated)) {
                            entry.playerBytes.set(0L);
                        }
                    }
                }
            }
            ctx.write(msg, promise);
        }

        @Override
        public void flush(ChannelHandlerContext ctx) {
            if (trafficMonitor.isActive()) {
                int total = entry.outboundBufferSize;
                entry.outboundBufferSize = 0;
                if (total > 0) {
                    trafficMonitor.onOutboundFlush(total);
                }
            } else {
                entry.outboundBufferSize = 0;
            }
            ctx.flush();
        }
    }

    private final class PreDecoder extends ChannelInboundHandlerAdapter {
        private final ChannelEntry entry;

        PreDecoder(ChannelEntry entry) {
            this.entry = entry;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (msg instanceof ByteBuf buf) {
                int size = buf.readableBytes();
                entry.inboundCompressed = size;
                if (trafficMonitor.isActive() && size > 0) {
                    trafficMonitor.onInboundPacket(size);
                }
            } else {
                entry.inboundCompressed = -1;
            }
            ctx.fireChannelRead(msg);
        }
    }

    private final class FinDecoder extends ChannelInboundHandlerAdapter {
        private final ChannelEntry entry;

        FinDecoder(ChannelEntry entry) {
            this.entry = entry;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (analyser.isRunning() && msg instanceof ByteBuf buf && buf.isReadable()) {
                PacketTypeCommon type = peekPacketType(PacketSide.CLIENT, entry.user, buf);
                if (type != null) {
                    analyser.record(entry.playerId, type, buf.readableBytes(), entry.inboundCompressed);
                }
            }
            ctx.fireChannelRead(msg);
        }
    }
}
