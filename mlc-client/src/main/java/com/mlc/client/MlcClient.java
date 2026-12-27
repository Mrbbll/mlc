package com.mlc.client;

import com.mlc.common.CameraState;
import com.mlc.common.ClientProtocol;
import com.mlc.common.CropSyncState;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class MlcClient implements ClientModInitializer {
    private enum Status { OFFLINE, WAITING, SENT, ACCEPTED, REJECTED }
    private Status status = Status.OFFLINE;
    private final String version = FabricLoader.getInstance().getModContainer("mlc_client")
            .orElseThrow().getMetadata().getVersion().getFriendlyString();

    private record Bridge(byte[] bytes) implements CustomPacketPayload {
        static final Type<Bridge> TYPE = new Type<>(Identifier.parse(ClientProtocol.CHANNEL));
        static final StreamCodec<FriendlyByteBuf, Bridge> CODEC = StreamCodec.of(
                (buf, frame) -> buf.writeBytes(frame.bytes()), buf -> {
                    int length = buf.readableBytes();
                    if (length > ClientProtocol.MAX_FRAME) {
                        buf.skipBytes(length);
                        return new Bridge(new byte[0]);
                    }
                    byte[] raw = new byte[length];
                    buf.readBytes(raw);
                    return new Bridge(raw);
                });

        @Override public Type<Bridge> type() { return TYPE; }
    }

    @Override
    public void onInitializeClient() {
        var camera = CameraController.INSTANCE;
        CameraControls.register();
        CameraOcclusion.register();
        FarmHud.register();
        CameraCommands.register(() -> status.name());
        PayloadTypeRegistry.clientboundPlay().register(Bridge.TYPE, Bridge.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Bridge.TYPE, Bridge.CODEC);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            CameraControls.reset(true);
            ClientCropRenderer.clear(client.level);
            FarmHud.clear();
            status = Status.WAITING;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            FarmHud.clear();
            status = Status.OFFLINE;
            CameraControls.reset(true);
            ClientCropRenderer.clear(client.level);
        });
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> {
            CameraControls.reset(false);
            ClientCropRenderer.clear(level);
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.player.isDeadOrDying()) {
                if (camera.isCustomActive()) CameraControls.reset(false);
                return;
            }
            CameraControls.tick(client);
            ClientCropRenderer.tick(client.level);
            // Paper may advertise its incoming plugin channels after JOIN.
            if (status == Status.WAITING && client.getConnection() != null && ClientPlayNetworking.canSend(Bridge.TYPE)) {
                status = Status.SENT;
                ClientPlayNetworking.send(new Bridge(ClientProtocol.encode(new ClientProtocol.Hello(ClientProtocol.VERSION, version, true))));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(Bridge.TYPE, (frame, context) ->
                ClientProtocol.decode(frame.bytes()).ifPresent(packet -> {
                    if (packet instanceof ClientProtocol.Ack ack && status == Status.SENT) {
                        status = ack.accepted() && ack.serverProtoVer() == ClientProtocol.VERSION
                                ? Status.ACCEPTED : Status.REJECTED;
                        if (status == Status.ACCEPTED)
                            context.player().sendOverlayMessage(Component.literal("MLC 客户端已连接"));
                    } else if (packet instanceof CameraState state && status == Status.ACCEPTED
                            && !context.player().isDeadOrDying()) {
                        CameraControls.apply(state);
                    } else if (packet instanceof ClientProtocol.FarmVitals vitals && status == Status.ACCEPTED) {
                        FarmHud.update(vitals);
                    } else if (packet instanceof CropSyncState crops && status == Status.ACCEPTED) {
                        ClientCropRenderer.apply(context.client().level, crops);
                    }
                }));
    }
}
