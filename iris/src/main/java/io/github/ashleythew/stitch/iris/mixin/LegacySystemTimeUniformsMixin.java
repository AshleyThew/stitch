package io.github.ashleythew.stitch.iris.mixin;

import io.github.ashleythew.stitch.iris.IrisClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where Iris 1.6 lists its clocks' uniforms: Minecraft's goes beside them. */
@Mixin(targets = "net.coderbot.iris.uniforms.SystemTimeUniforms", remap = false)
abstract class LegacySystemTimeUniformsMixin {

    @Inject(method = "addSystemTimeUniforms", at = @At("TAIL"))
    private static void stitch$clock(@Coerce Object uniforms, CallbackInfo ci) {
        IrisClock.register(uniforms);
    }
}
