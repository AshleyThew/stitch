package io.github.ashleythew.stitch.iris.mixin;

import io.github.ashleythew.stitch.iris.IrisOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where Iris 1.6 has drawn the shader pack's last pass: Stitch's overlay goes over it. */
@Mixin(targets = "net.coderbot.iris.postprocess.FinalPassRenderer", remap = false)
abstract class LegacyFinalPassRendererMixin {

    @Inject(method = "renderFinalPass", at = @At("RETURN"))
    private void stitch$overlay(CallbackInfo ci) {
        IrisOverlay.draw(this);
    }
}
