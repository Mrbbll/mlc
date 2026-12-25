package com.mlc.client.mixin;

import com.mlc.client.ClientCropRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 收到服务端单格方块更新包后，立即保持已知的农场耕地湿润状态，防止右键取消交互导致耕地闪烁变干。
 */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    @Shadow
    private ClientLevel level;

    @Inject(method = "handleBlockUpdate", at = @At("TAIL"))
    private void mlc$keepFarmlandMoisture(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        if (level != null) {
            ClientCropRenderer.reconcileBlock(level, packet.getPos());
        }
    }
}
