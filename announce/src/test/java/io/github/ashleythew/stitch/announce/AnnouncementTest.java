package io.github.ashleythew.stitch.announce;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.MessageToByteEncoder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The announcement on a pipeline laid out as the game's: vanilla's handlers, and Forge's vanilla connection
 * filter before packet_handler as Forge's NetworkFilters adds it.
 */
class AnnouncementTest {

    /** A packet as the game hands it to the encoder: its id, channel and body. */
    record Payload(int id, String channel, String body) {
    }

    /** Encodes a Payload as a custom payload packet: id, channel (a length-prefixed string), body. */
    static final class Encoder extends MessageToByteEncoder<Payload> {

        @Override
        protected void encode(ChannelHandlerContext ctx, Payload msg, ByteBuf out) {
            writeVarInt(out, msg.id());
            byte[] channel = msg.channel().getBytes(StandardCharsets.UTF_8);
            writeVarInt(out, channel.length);
            out.writeBytes(channel);
            out.writeBytes(msg.body().getBytes(StandardCharsets.UTF_8));
        }
    }

    @BeforeAll
    static void channels() {
        Announcement.channels("0.6.7-SNAPSHOT", 1);
    }

    private static EmbeddedChannel connection(boolean forge) {
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast("prepender", new ChannelOutboundHandlerAdapter());
        channel.pipeline().addLast("encoder", new Encoder());
        channel.pipeline().addLast("packet_handler", new ChannelOutboundHandlerAdapter());
        if (forge) {
            channel.pipeline().addBefore("packet_handler", "forge:vanilla_filter", new ChannelOutboundHandlerAdapter());
        }
        Announcement.install(channel);
        channel.runPendingTasks();
        return channel;
    }

    /** Forge on 1.20.1 loses the server's answer when channelActive takes long: it only queues a task. */
    @Test
    void leavesItsWorkToATaskAfterTheConnectionsOwn() {
        EmbeddedChannel channel = new EmbeddedChannel();
        List<String> order = new ArrayList<>();
        channel.pipeline().addLast("encoder", new Encoder());
        channel.eventLoop().execute(() -> order.addAll(channel.pipeline().names()));
        Announcement.install(channel);
        assertTrue(channel.pipeline().names().stream().noneMatch(n -> n.startsWith("stitch_")));
        channel.runPendingTasks();
        assertTrue(order.stream().noneMatch(n -> n.startsWith("stitch_")), order.toString());
        assertTrue(channel.pipeline().names().contains("stitch_announce_watcher"));
        channel.finishAndReleaseAll();
    }

    private static String channelOf(ByteBuf buf) {
        ByteBuf copy = buf.duplicate();
        readVarInt(copy);
        int length = readVarInt(copy);
        return copy.readCharSequence(length, StandardCharsets.UTF_8).toString();
    }

    @Test
    void registersAfterTheBrandWithItsId() {
        for (boolean forge : new boolean[] {false, true}) {
            EmbeddedChannel channel = connection(forge);
            channel.writeOutbound(new Payload(0x0c, "minecraft:test", "x"));
            // compression arrives during login, in front of the encoder
            channel.pipeline().addBefore("encoder", "compress", new ChannelOutboundHandlerAdapter());
            channel.writeOutbound(new Payload(0x0c, "minecraft:brand", "\u0005forge"));
            channel.writeOutbound(new Payload(0x0c, "minecraft:brand", "\u0005forge"));

            assertEquals("minecraft:test", channelOf(channel.readOutbound()));
            assertEquals("minecraft:brand", channelOf(channel.readOutbound()));
            ByteBuf register = channel.readOutbound();
            assertEquals(0x0c, readVarInt(register.duplicate()));
            assertEquals("minecraft:register", channelOf(register));
            String all = register.toString(StandardCharsets.UTF_8);
            assertTrue(all.endsWith("stitch:installed\0stitch:format/1\0stitch:version/0.6.7-snapshot"), all);
            // once only: the handlers are gone
            assertEquals("minecraft:brand", channelOf(channel.readOutbound()));
            assertNull(channel.readOutbound());
            assertTrue(channel.pipeline().names().stream().noneMatch(n -> n.startsWith("stitch_")), channel.pipeline().names().toString());
            assertTrue(channel.isOpen());
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void brandPacketId() {
        ByteBuf brand = Unpooled.buffer();
        new Encoder().encode(null, new Payload(300, "minecraft:brand", "forge"), brand);
        assertEquals(300, Announcement.brandPacketId(brand));
        assertEquals(0, brand.readerIndex());
        ByteBuf other = Unpooled.buffer();
        new Encoder().encode(null, new Payload(1, "minecraft:brane", "forge"), other);
        assertEquals(-1, Announcement.brandPacketId(other));
        assertEquals(-1, Announcement.brandPacketId(Unpooled.wrappedBuffer(new byte[] {(byte) 0x80})));
    }

    private static void writeVarInt(ByteBuf buf, int value) {
        while ((value & ~0x7f) != 0) {
            buf.writeByte((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        buf.writeByte(value);
    }

    private static int readVarInt(ByteBuf buf) {
        int value = 0;
        for (int i = 0; ; i++) {
            byte b = buf.readByte();
            value |= (b & 0x7f) << (7 * i);
            if ((b & 0x80) == 0) {
                return value;
            }
        }
    }
}
