package com.mlc.network;

import com.github.retrooper.packetevents.PacketEvents;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.LongAdder;

final class OutboundMeter {
    private static final String HANDLER = "mlc-network-outbound";
    private final Map<UUID, Counter> connections = new HashMap<>();

    private record Counter(Channel channel, LongAdder bytes) {}

    void attach(Player player) {
        if (connections.containsKey(player.getUniqueId())) return;
        var user = PacketEvents.getAPI().getPlayerManager().getUser(player);
        if (user == null || !(user.getChannel() instanceof Channel channel)) return;
        var bytes = new LongAdder();
        connections.put(player.getUniqueId(), new Counter(channel, bytes));
        channel.eventLoop().execute(() -> {
            if (!channel.isActive()) return;
            channel.pipeline().addFirst(HANDLER, new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                    if (msg instanceof ByteBuf buffer) bytes.add(buffer.readableBytes());
                    ctx.write(msg, promise);
                }
            });
        });
    }

    void remove(UUID id) {
        Counter counter = connections.remove(id);
        if (counter == null) return;
        Channel channel = counter.channel();
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(HANDLER) != null) channel.pipeline().remove(HANDLER);
        });
    }

    Map<UUID, Long> sample() {
        var result = new HashMap<UUID, Long>();
        connections.forEach((id, counter) -> result.put(id, counter.bytes().sumThenReset()));
        return result;
    }

    void close() {
        for (UUID id : connections.keySet().toArray(UUID[]::new)) remove(id);
    }
}
