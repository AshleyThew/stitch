package io.github.ashleythew.stitch.iris.mixin;

import io.github.ashleythew.stitch.iris.IrisOverlayProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Before Iris (1.12 on) checks that it knows every image a program writes to: it is told of Stitch's overlay. */
@Mixin(targets = "net.irisshaders.iris.samplers.ProgramSamplers", remap = false)
abstract class ProgramSamplersMixin {

    @Inject(method = "finish", at = @At("HEAD"))
    private void stitch$overlay(CallbackInfo ci) {
        IrisOverlayProgram.register(this);
    }
}
