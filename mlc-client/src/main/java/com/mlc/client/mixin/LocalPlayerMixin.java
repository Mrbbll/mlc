package com.mlc.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mlc.client.CameraController;
import com.mlc.client.ScreenMovement;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
    @ModifyReturnValue(method = "modifyInput", at = @At("RETURN"))
    private Vec2 mlc$screenMovement(Vec2 input) {
        var camera = CameraController.INSTANCE;
        var player = (LocalPlayer)(Object)this;
        if (!camera.isCustomActive() || input.lengthSquared() == 0 || player.isPassenger()) return input;
        var moved = ScreenMovement.rotate(camera.getCurrentYaw(), player.getYRot(), input.x, input.y);
        return new Vec2(moved.left(), moved.forward());
    }

    // In fixed/top-down view, any WASD direction counts as forward impulse for sprinting
    // so toggle-sprint works omnidirectionally regardless of cursor aim facing.
    @ModifyExpressionValue(
            method = {"aiStep", "canStartSprinting", "shouldStopRunSprinting", "shouldStopSwimSprinting"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;hasForwardImpulse()Z")
    )
    private boolean mlc$omnidirectionalSprintImpulse(boolean vanilla) {
        if (vanilla) return true;
        var player = (LocalPlayer)(Object)this;
        if (!CameraController.INSTANCE.isCustomActive() || player.isPassenger()) return false;
        return player.input.getMoveVector().lengthSquared() > 1.0E-10f;
    }
}
