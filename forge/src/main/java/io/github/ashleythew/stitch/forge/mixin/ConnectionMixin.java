package io.github.ashleythew.stitch.forge.mixin;

import io.github.ashleythew.stitch.announce.Announcement;
import io.netty.channel.ChannelHandlerContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where a connection's channel is up: Announcement watches it, to register Stitch's plugin channels with the
 * server. Forge runs Minecraft's classes under their own names on every release (only methods and fields
 * were SRG's before 1.20.6), and channelActive, being Netty's, keeps its name under both, so one target by
 * name needs no refmap.
 */
@Pseudo
@Mixin(targets = "net.minecraft.network.Connection", remap = false)
abstract class ConnectionMixin {

    @Inject(method = "channelActive", at = @At("TAIL"))
    private void stitch$announce(ChannelHandlerContext ctx, CallbackInfo ci) {
        try {
            Announcement.install(ctx.channel());
        } catch (RuntimeException e) {
            // the connection itself matters more than the announcement
        }
    }
}
