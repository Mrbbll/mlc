package com.mlc.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mlc.client.CursorAim;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
abstract class LevelExtractorMixin {
    @ModifyExpressionValue(method = "extractBlockOutline", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;hitResult:Lnet/minecraft/world/phys/HitResult;"))
    private HitResult mlc$preview(HitResult vanilla) {
        return CursorAim.outline() != null ? CursorAim.outline() : vanilla;
    }

    @Inject(method = "extractBlockOutline", at = @At("TAIL"))
    private void mlc$highlight(Camera camera, LevelRenderState state, CallbackInfo ci) {
        var block = state.blockOutlineRenderState;
        if (block != null && CursorAim.outline() != null && !block.highContrast()) {
            state.blockOutlineRenderState = new BlockOutlineRenderState(block.pos(), block.isTranslucent(),
                    true, block.shape(), block.collisionShape(), block.occlusionShape(), block.interactionShape());
        }
    }
}
