package com.mlc.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mlc.client.CameraOcclusion;
import com.mlc.client.OcclusionVolume;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Sodium reuses one LevelSlice per worker, refreshing it on each copyData call.
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
abstract class SodiumLevelSliceMixin {
    @Shadow @Final private ClientLevel level;
    @Unique private OcclusionVolume mlc$hidden;

    @Inject(method = "copyData", at = @At("HEAD"))
    private void mlc$captureMask(CallbackInfo ci) {
        mlc$hidden = CameraOcclusion.snapshot(level);
    }

    @ModifyReturnValue(method = "getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
    private BlockState mlc$cutaway(BlockState state, int x, int y, int z) {
        return mlc$hidden != null && mlc$hidden.hides((BlockGetter)(Object)this, state, x, y, z)
                ? Blocks.AIR.defaultBlockState() : state;
    }
}
