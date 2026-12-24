package com.mlc.client;

import com.mlc.common.ClientProtocol;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class MlcClient implements ClientModInitializer {
    private record Hello(byte version) implements CustomPacketPayload {
        static final Type<Hello> TYPE = new Type<>(Identifier.parse(ClientProtocol.CHANNEL));
        static final StreamCodec<FriendlyByteBuf, Hello> CODEC = StreamCodec.of(
                (buf, hello) -> buf.writeByte(hello.version()), buf -> new Hello(buf.readByte()));

        @Override
        public Type<Hello> type() {
            return TYPE;
        }
    }

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.clientboundPlay().register(Hello.TYPE, Hello.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Hello.TYPE, Hello.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Hello.TYPE, (hello, context) -> {
            if (hello.version() != ClientProtocol.VERSION) return;
            context.responseSender().sendPacket(new Hello(ClientProtocol.VERSION));
            context.player().sendOverlayMessage(Component.literal("MLC 客户端已连接"));
        });
    }
}
