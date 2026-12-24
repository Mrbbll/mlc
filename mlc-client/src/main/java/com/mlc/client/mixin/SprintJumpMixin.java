package com.mlc.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mlc.client.CameraController;
import com.mlc.client.ScreenMovement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class SprintJumpMixin {
    // Vanilla adds a separate horizontal impulse in the direction of the player's head.
    @ModifyExpressionValue(method = "jumpFromGround", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getYRot()F"))
    private float mlc$jumpDirection(float yaw) {
        if (!((Object)this instanceof LocalPlayer player) || player != Minecraft.getInstance().player
                || !CameraController.INSTANCE.isCustomActive() || player.isPassenger()) return yaw;
        var input = player.input.getMoveVector();
        return input.lengthSquared() == 0 ? yaw
                : ScreenMovement.jumpYaw(CameraController.INSTANCE.getCurrentYaw(), input.x, input.y);
    }
}
