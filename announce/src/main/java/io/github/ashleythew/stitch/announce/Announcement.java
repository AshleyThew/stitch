package io.github.ashleythew.stitch.announce;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.channel.local.LocalChannel;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Tells a server Stitch is installed, as a plugin channel registration: alongside the brand the client sends
 * as it joins, a minecraft:register payload naming Stitch's channels, which Bukkit servers keep as the
 * player's listening plugin channels. Nothing is ever sent on the channels themselves.
 * <p>
 * The payload goes in at the Netty level, so no Minecraft name is needed and nothing depends on how a
 * release builds its custom payloads (their codecs from 1.20.5 drop the bytes of a payload the client has no
 * codec for): the brand packet, as the encoder writes it, gives the custom payload packet's id in whichever
 * phase the brand goes out in (play until 1.20.1, configuration from 1.20.2), and the register packet is
 * written straight after it with the same id, the channel id and the names separated by NUL bytes, a
 * layout unchanged since 1.13. A server that doesn't know minecraft:register drops it, as vanilla drops any
 * payload it has no use for.
 * <p>
 * Fabric and Forge both call it, from a mixin on Connection.channelActive: it names nothing of either
 * loader's or of Minecraft's. Forge's own handlers (its vanilla connection filters, added before
 * packet_handler) work on packets before the encoder, so they sit on the other side of it from the writer.
 */
public final class Announcement {

    private static final String ENCODER = "encoder";
    private static final String WATCHER = "stitch_announce_watcher";
    private static final String WRITER = "stitch_announce";
    private static final byte[] BRAND = "minecraft:brand".getBytes(StandardCharsets.UTF_8);
    private static final byte[] REGISTER = "minecraft:register".getBytes(StandardCharsets.UTF_8);

    private static volatile byte[] names;

    private Announcement() {
    }

    /**
     * The channels to register: stitch:installed, stitch:format/&lt;stitch format&gt; and
     * stitch:version/&lt;mod version&gt;, the version in the characters a channel name may hold.
     */
    public static void channels(String version, int format) {
        String safe = version.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        String all = String.join("\0", List.of("stitch:installed", "stitch:format/" + format,
            ("stitch:version/" + safe).substring(0, Math.min(64, 15 + safe.length()))));
        names = all.getBytes(StandardCharsets.UTF_8);
        // loaded here, not while a connection comes up: see install
        new Install(null);
    }

    /**
     * Watches a connection the client opens to a server. Singleplayer's (a local channel) and the
     * connections a game open to LAN accepts (children of its server channel) are left alone.
     * <p>
     * Called inside channelActive, which mustn't be held up. Forge on 1.20.1 turns the channel's reading
     * on in a task of its own that waits for channelActive to end, while the thread that connects already
     * sends the login and turns reading off for it: with the two crossed, reading never comes back on, the
     * client hears nothing of the server and times out. So everything here, the loading of its classes above
     * all, is left to a task after that one; the brand is written long after.
     */
    public static void install(Channel channel) {
        if (names != null) {
            channel.eventLoop().execute(new Install(channel));
        }
    }

    private static final class Install implements Runnable {

        private final Channel channel;

        Install(Channel channel) {
            this.channel = channel;
        }

        @Override
        public void run() {
            try {
                watch(channel);
            } catch (RuntimeException e) {
                // the connection itself matters more than the announcement
            }
        }
    }

    private static void watch(Channel channel) {
        if (channel instanceof LocalChannel || channel.parent() != null) {
            return;
        }
        ChannelPipeline pipeline = channel.pipeline();
        // last, so it sees every packet the connection writes (it writes to the channel itself) before
        // the encoder; from 1.20.5 the encoder only arrives with the first protocol
        if (pipeline.get(WATCHER) == null) {
            pipeline.addLast(WATCHER, new Watcher());
        }
    }

    /**
     * Sees each packet before it's encoded and keeps the writer straight after the encoder, where it reads
     * the packet's bytes before compression: compression is added during login, before or after the
     * encoder's place depending on the release.
     */
    private static final class Watcher extends ChannelOutboundHandlerAdapter {

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            try {
                ChannelPipeline pipeline = ctx.pipeline();
                List<String> order = pipeline.names();
                int encoder = order.indexOf(ENCODER);
                if (encoder >= 0 && order.indexOf(WRITER) != encoder - 1) {
                    if (pipeline.get(WRITER) != null) {
                        pipeline.remove(WRITER);
                    }
                    // a new one: a handler that isn't sharable can't be added twice
                    pipeline.addBefore(ENCODER, WRITER, new Writer());
                }
            } catch (RuntimeException e) {
                done(ctx.pipeline());
            }
            ctx.write(msg, promise);
        }
    }

    /** Writes the register packet after the brand packet, then takes itself and the watcher away. */
    private static final class Writer extends ChannelOutboundHandlerAdapter {

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            int id = msg instanceof ByteBuf buf ? brandPacketId(buf) : -1;
            ctx.write(msg, promise);
            if (id >= 0) {
                byte[] payload = names;
                ByteBuf register = ctx.alloc().buffer(10 + REGISTER.length + payload.length);
                writeVarInt(register, id);
                writeVarInt(register, REGISTER.length);
                register.writeBytes(REGISTER);
                register.writeBytes(payload);
                ctx.write(register, ctx.voidPromise());
                done(ctx.pipeline());
            }
        }
    }

    private static void done(ChannelPipeline pipeline) {
        for (String name : new String[] {WRITER, WATCHER}) {
            if (pipeline.get(name) != null) {
                pipeline.remove(name);
            }
        }
    }

    /** The packet's id if it's a custom payload packet on minecraft:brand, else -1; the buffer is left as it is. */
    static int brandPacketId(ByteBuf buf) {
        int at = buf.readerIndex();
        int end = buf.writerIndex();
        long id = readVarInt(buf, at, end);
        if (id < 0) {
            return -1;
        }
        at += (int) (id >>> 32);
        long length = readVarInt(buf, at, end);
        if (length < 0 || (int) length != BRAND.length) {
            return -1;
        }
        at += (int) (length >>> 32);
        if (end - at < BRAND.length) {
            return -1;
        }
        for (int i = 0; i < BRAND.length; i++) {
            if (buf.getByte(at + i) != BRAND[i]) {
                return -1;
            }
        }
        return (int) id;
    }

    /** A VarInt at an index: its value in the low half and its length in bytes in the high half, or -1. */
    private static long readVarInt(ByteBuf buf, int at, int end) {
        int value = 0;
        for (int i = 0; i < 5 && at + i < end; i++) {
            byte b = buf.getByte(at + i);
            value |= (b & 0x7f) << (7 * i);
            if ((b & 0x80) == 0) {
                return value < 0 ? -1 : ((long) (i + 1) << 32) | value;
            }
        }
        return -1;
    }

    private static void writeVarInt(ByteBuf buf, int value) {
        while ((value & ~0x7f) != 0) {
            buf.writeByte((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        buf.writeByte(value);
    }
}
