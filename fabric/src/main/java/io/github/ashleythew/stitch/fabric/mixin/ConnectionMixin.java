package io.github.ashleythew.stitch.fabric.mixin;

import io.github.ashleythew.stitch.announce.Announcement;
import io.netty.channel.ChannelHandlerContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where a connection's channel is up: Announcement watches it, to register Stitch's plugin channels with the
 * server. Connection is a Netty handler under intermediary's name before 26.1 and Minecraft's own from 26.1,
 * and channelActive, being Netty's, has the same name and arguments under both; the target the running
 * game doesn't have is skipped.
 */
@Pseudo
@Mixin(targets = {"net.minecraft.class_2535", "net.minecraft.network.Connection"}, remap = false)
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
