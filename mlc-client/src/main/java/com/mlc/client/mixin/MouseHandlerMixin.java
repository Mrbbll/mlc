package com.mlc.client.mixin;

import com.mlc.client.CursorAim;
import com.mlc.client.CameraDrag;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void mlc$button(long handle, MouseButtonInfo info, int action, CallbackInfo ci) {
        if (CameraDrag.button(info.button(), action == 1)) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void mlc$scroll(long handle, double x, double y, CallbackInfo ci) {
        if (CameraDrag.scroll(y)) ci.cancel();
    }

    @Inject(method = "onMove", at = @At("HEAD"))
    private void mlc$drag(long handle, double x, double y, double dx, double dy, CallbackInfo ci) {
        CameraDrag.move(x, y);
    }

    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void mlc$keepCursorFree(CallbackInfo ci) {
        if (CursorAim.freeCursor()) ci.cancel();
    }
}
