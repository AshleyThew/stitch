package io.github.ashleythew.stitch.optifine;

import io.github.ashleythew.stitch.core.Stitch;
import io.github.ashleythew.stitch.core.Weaver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class OptiFineShapeTest {

    private static final String VERTEX = """
        #version 150
        in vec3 vaPosition;
        in vec2 vaUV0;
        $DECLARED
        out vec2 texcoord;
        void main() {
            texcoord = vaUV0;
            gl_Position = vec4(vaPosition, 1.0);
        }
        """;

    private static Stitch stitch(String requires) {
        return Stitch.read("test:s", "{\"format\": 1, \"targets\": [\"text_world\"], \"vertex\": \"test:v\", \"uniforms\": [\"game_time\"], \"requires\": [\""
            + requires + "\"]}", Map.of("test:v", "void stitch_vertex(inout StitchVertex v) {}")::get);
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    private static String weave(String program, String declared, String requires) {
        String vertex = VERTEX.replace("$DECLARED", declared);
        Weaver.Woven w = Weaver.weave(vertex, null, OptiFineShape.of(program, vertex, true), List.of(stitch(requires)));
        assertEquals(List.of("test:s"), w.applied());
        return w.vertex();
    }

    @Test
    void viewMatrixDeclaredOnceInAList() {
        for (String declared : List.of("uniform mat4 gbufferModelView, gbufferModelViewInverse;",
            "uniform mat4 gbufferModelViewInverse, gbufferModelView;")) {
            assertEquals(0, count(weave("gbuffers_textured", declared, "view_rotation"), "uniform mat4 gbufferModelView;"), declared);
        }
        assertEquals(1, count(weave("gbuffers_textured", "", "view_rotation"), "uniform mat4 gbufferModelView;"));
    }

    @Test
    void tangentDeclaredOnceInAList() {
        String woven = weave("gbuffers_entities", "attribute vec4 mc_Entity,\n    at_tangent;", "tangent");
        assertEquals(0, count(woven, "vec4 at_tangent;"));
        assertEquals(1, count(weave("gbuffers_entities", "", "tangent"), "in vec4 at_tangent;"));
    }

    @Test
    void minecraftsClock() {
        // the shader pack's clock runs, but isn't the world's: a stitch that needs that one is left out
        String vertex = VERTEX.replace("$DECLARED", "");
        assertFalse(OptiFineShape.of("gbuffers_entities", vertex, true).capabilities().contains("world_time"));
        OptiFineClock.ticks(() -> 5);
        try {
            String woven = weave("gbuffers_entities", "", "world_time");
            assertEquals(1, count(woven, "uniform float " + OptiFineClock.UNIFORM + ";"));
        } finally {
            OptiFineClock.ticks(null);
        }
        // the day's fraction, going on between ticks and never past the next
        assertEquals(6000.0 / 24000, OptiFineClock.time(24000L * 90 + 6000, 0), 1e-7);
        assertEquals(6000.5 / 24000, OptiFineClock.time(24000L * 90 + 6000, 25_000_000L), 1e-7);
        assertEquals(6001.0 / 24000, OptiFineClock.time(24000L * 90 + 6000, 900_000_000L), 1e-7);
    }
}
