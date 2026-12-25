package com.mlc.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mlc.client.CameraOcclusion;
import com.mlc.client.OcclusionVolume;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSectionRegion.class)
abstract class RenderSectionRegionMixin {
    @Shadow @Final private ClientLevel level;
    @Unique private OcclusionVolume mlc$hidden;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void mlc$captureMask(CallbackInfo ci) {
        mlc$hidden = CameraOcclusion.snapshot(level);
    }

    @ModifyReturnValue(method = "getBlockState", at = @At("RETURN"))
    private BlockState mlc$cutaway(BlockState state, BlockPos pos) {
        return mlc$hidden != null && mlc$hidden.hides((BlockGetter)(Object)this, state, pos.getX(), pos.getY(), pos.getZ()) ? Blocks.AIR.defaultBlockState() : state;
    }
}
