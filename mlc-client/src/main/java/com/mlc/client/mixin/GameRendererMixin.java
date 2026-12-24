package com.mlc.client.mixin;

import com.mlc.client.CameraController;
import net.minecraft.client.CameraType;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Shadow public abstract GameRenderState gameRenderState();

    @Inject(method = "extractOptions", at = @At("TAIL"))
    private void mlc$renderOptions(CallbackInfo ci) {
        if (!CameraController.INSTANCE.isCustomActive()) return;
        var options = gameRenderState().optionsRenderState;
        options.cameraType = CameraType.THIRD_PERSON_BACK;
        options.bobView = false;
    }
}
