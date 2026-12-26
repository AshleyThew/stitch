package io.github.ashleythew.stitch.iris.mixin;

import io.github.ashleythew.stitch.iris.IrisClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where Iris (1.7 on) lists its clocks' uniforms, frameTimeCounter among them: Minecraft's goes beside them. */
@Mixin(targets = "net.irisshaders.iris.uniforms.SystemTimeUniforms", remap = false)
abstract class SystemTimeUniformsMixin {

    @Inject(method = "addSystemTimeUniforms", at = @At("TAIL"))
    private static void stitch$clock(@Coerce Object uniforms, CallbackInfo ci) {
        IrisClock.register(uniforms);
    }
}
