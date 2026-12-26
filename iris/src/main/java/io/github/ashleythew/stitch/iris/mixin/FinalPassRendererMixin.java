package io.github.ashleythew.stitch.iris.mixin;

import io.github.ashleythew.stitch.iris.IrisOverlay;
import io.github.ashleythew.stitch.iris.IrisOverlayProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where Iris (1.7 on) has drawn the shader pack's last pass into Minecraft's own picture, before any screen:
 * Stitch's overlay goes over it.
 */
@Mixin(targets = "net.irisshaders.iris.pipeline.FinalPassRenderer", remap = false)
abstract class FinalPassRendererMixin {

    @Inject(method = "<init>", at = @At("RETURN"))
    private void stitch$prepareOverlay(CallbackInfo ci) {
        IrisOverlayProgram.prepare(this);
    }

    @Inject(method = "destroy", at = @At("HEAD"), require = 0)
    private void stitch$destroyOverlay(CallbackInfo ci) {
        IrisOverlayProgram.destroy(this);
    }

    @Inject(method = "renderFinalPass", at = @At("RETURN"))
    private void stitch$overlay(CallbackInfo ci) {
        IrisOverlay.draw(this);
    }
}
