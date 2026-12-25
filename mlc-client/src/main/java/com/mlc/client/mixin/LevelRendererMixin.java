package com.mlc.client.mixin;

import com.mlc.client.CursorAim;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * 俯视/自由光标模式下，对处于操作范围内的目标方块加粗高亮描边。
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    private static final int BACKING_COLOR = 0xE614181F;
    private static final int HIGHLIGHT_COLOR = 0xFFFFDF5C;
    private static final float BACKING_WIDTH = 8.0f;
    private static final float HIGHLIGHT_WIDTH = 4.5f;

    @ModifyArgs(
            method = "submitBlockOutline",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;submitHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/state/level/BlockOutlineRenderState;IFZ)V",
                    ordinal = 0
            )
    )
    private void mlc$boldBackingOutline(Args args) {
        if (CursorAim.outline() == null) {
            return;
        }
        float width = args.get(5);
        args.set(4, BACKING_COLOR);
        args.set(5, Math.max(width, BACKING_WIDTH));
    }

    @ModifyArgs(
            method = "submitBlockOutline",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;submitHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/state/level/BlockOutlineRenderState;IFZ)V",
                    ordinal = 1
            )
    )
    private void mlc$boldHighlightOutline(Args args) {
        if (CursorAim.outline() == null) {
            return;
        }
        float width = args.get(5);
        args.set(4, HIGHLIGHT_COLOR);
        args.set(5, Math.max(width, HIGHLIGHT_WIDTH));
    }
}
