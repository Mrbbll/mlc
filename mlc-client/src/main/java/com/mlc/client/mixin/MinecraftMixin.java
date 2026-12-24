package com.mlc.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mlc.client.CameraDrag;
import com.mlc.client.CursorAim;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void mlc$preventDragActions(CallbackInfo ci) {
        CameraDrag.suppressActions();
    }

    // Both tick input and render extraction call pick. Minecraft also updates crosshairPickEntity here.
    @ModifyExpressionValue(method = "pick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;raycastHitResult(FLnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult mlc$pick(HitResult vanilla, float partialTick) {
        return CursorAim.pick(vanilla, partialTick);
    }

    @ModifyExpressionValue(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MouseHandler;isMouseGrabbed()Z"))
    private boolean mlc$continueMining(boolean grabbed) {
        return grabbed || (CursorAim.freeCursor() && !CameraDrag.adjusting());
    }
}
