package com.mlc.client.mixin;

import com.mlc.client.CameraController;
import com.mlc.client.CameraControls;
import com.mlc.client.CameraOcclusion;
import com.mlc.client.CursorAim;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow private Vec3 position;
    @Shadow private float xRot;
    @Shadow private float yRot;
    @Shadow private float fov;
    @Shadow private boolean detached;
    @Shadow public abstract float getCameraEntityPartialTicks(DeltaTracker delta);
    @Shadow protected abstract void setPosition(double x, double y, double z);
    @Shadow protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void mlc$skipCollision(float distance, CallbackInfoReturnable<Float> cir) {
        if (CameraController.INSTANCE.bypassZoom(System.nanoTime())) cir.setReturnValue(distance);
    }

    // Vanilla pose and world FOV are ready, but neither frustum nor projection has been built.
    @Inject(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;calculateHudFov(F)F"))
    private void mlc$pose(DeltaTracker delta, CallbackInfo ci) {
        var controller = CameraController.INSTANCE;
        var pos = new CameraController.Position(position.x(), position.y(), position.z());
        var center = CursorAim.freeCursor() ? CameraControls.center(getCameraEntityPartialTicks(delta)) : null;
        var pose = controller.frame(new CameraController.Pose(pos, yRot, xRot, fov), System.nanoTime(), center);
        if (!controller.isCustomActive()) return;
        setRotation((float) pose.yaw(), (float) pose.pitch());
        setPosition(pose.pos().x(), pose.pos().y(), pose.pos().z());
        fov = (float) pose.fov();
        detached = true;
        if (center != null) CameraOcclusion.update(pose.pos(), getCameraEntityPartialTicks(delta));
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void mlc$thirdPerson(CameraRenderState state, DeltaTracker delta, CallbackInfo ci) {
        if (CameraController.INSTANCE.isCustomActive()) state.isFirstPerson = false;
    }
}
