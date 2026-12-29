package io.github.ashleythew.stitch.iris;

import io.github.ashleythew.stitch.core.Stitch;
import io.github.ashleythew.stitch.core.Weaver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisShapeTest {

    private static final String VERTEX = """
        #version 330 core
        in vec3 iris_Position;
        in vec2 iris_UV0;
        $DECLARED
        out vec2 texcoord;
        void main() {
            texcoord = iris_UV0;
            gl_Position = vec4(iris_Position, 1.0);
        }
        """;

    private static final String FRAGMENT = """
        #version 330 core
        uniform sampler2D gtexture;
        in vec2 texcoord;
        layout(location = 0) out vec4 iris_FragData0;
        void main() {
            iris_FragData0 = texture(gtexture, texcoord);
        }
        """;

    private static Stitch stitch(String requires) {
        return Stitch.read("test:s", "{\"format\": 1, \"targets\": [\"text_world\"], \"vertex\": \"test:v\", \"requires\": [\""
            + requires + "\"]}", Map.of("test:v", "void stitch_vertex(inout StitchVertex v) {}")::get);
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    private static String weave(String name, String declared, String requires) {
        String vertex = VERTEX.replace("$DECLARED", declared);
        Weaver.Woven w = Weaver.weave(vertex, FRAGMENT, IrisShape.of(name, vertex, FRAGMENT), List.of(stitch(requires)));
        assertEquals(List.of("test:s"), w.applied());
        return w.vertex();
    }

    @Test
    void viewMatrixDeclaredOnceInAList() {
        // BSL declares two matrices in one statement; the view matrix may come first or second
        for (String declared : List.of("uniform mat4 gbufferModelView, gbufferModelViewInverse;",
            "uniform mat4 gbufferModelViewInverse, gbufferModelView;",
            "uniform mat4 gbufferProjection,\n    gbufferModelView ,gbufferModelViewInverse;")) {
            String woven = weave("gbuffers_textured", declared, "view_rotation");
            assertEquals(0, count(woven, "uniform mat4 gbufferModelView;"), declared);
            assertEquals(1, count(woven, declared), declared);
        }
        assertEquals(1, count(weave("gbuffers_textured", "", "view_rotation"), "uniform mat4 gbufferModelView;"));
        // the shadow pass reads its own view matrix
        String shadow = weave("shadow_textured", "uniform mat4 shadowProjection, shadowModelView;", "vertex_corner");
        assertEquals(0, count(shadow, "uniform mat4 shadowModelView;"));
    }

    @Test
    void minecraftsClock() {
        // the day's fraction of a game time, however long the world has run, with the frame's part of a tick
        assertEquals(0.0, IrisClock.time(0, 0.0f));
        assertEquals((6000 + 0.5) / 24000.0, IrisClock.time(24000L * 90000 + 6000, 0.5f), 1e-9);
        // without Iris to give it, a stitch still runs on the shader pack's
        Stitch s = Stitch.read("test:s", "{\"format\": 1, \"targets\": [\"item_world\"], \"vertex\": \"test:v\", \"uniforms\": [\"game_time\"]}",
            Map.of("test:v", "void stitch_vertex(inout StitchVertex v) { v.position.y += stitch_game_time; }")::get);
        String vertex = VERTEX.replace("$DECLARED", "");
        String woven = Weaver.weave(vertex, FRAGMENT, IrisShape.of("entities_cutout", vertex, FRAGMENT), List.of(s)).vertex();
        assertEquals(1, count(woven, "uniform float frameTimeCounter;"));
        assertFalse(woven.contains(IrisClock.UNIFORM));
    }

    /** The matrices as Iris 1.12 on Minecraft 26.4 declares them, in both stages. */
    private static final String BLOCKS = """
        layout(std140) uniform iris_DynamicTransforms {
        mat4 ModelViewMat;
        mat4 TextureMat;
        vec4 ColorModulator;
        vec3 ModelOffset;
        } iris_transforms;
        layout(std140) uniform iris_Projection { mat4 iris_ProjMat; };
        """;

    @Test
    void depthFromMatricesInUniformBlocks() {
        // 26.4: the projection reversed, undone for the shader pack and turned round again at the end of main
        String vertex = VERTEX.replace("$DECLARED", BLOCKS + """
                mat4 iris_undoRevZ(mat4 p) { return p; }
                vec4 ftransform() { return iris_undoRevZ(iris_ProjMat) * iris_transforms.ModelViewMat * vec4(iris_Position, 1.0f); }
                """)
            .replace("gl_Position = vec4(iris_Position, 1.0);",
                "gl_Position = ftransform();\n    gl_Position.z = 0.5f * (gl_Position.w - gl_Position.z);");
        String fragment = FRAGMENT.replace("uniform sampler2D gtexture;", "uniform sampler2D gtexture;\n" + BLOCKS);
        assertTrue(IrisShape.of("gbuffers_textured", vertex, fragment).capabilities().containsAll(List.of("fragment_depth", "fragment_position")));
        Weaver.Woven w = Weaver.weave(vertex, fragment, IrisShape.of("gbuffers_textured", vertex, fragment), List.of(stitch("fragment_depth")));
        assertEquals(List.of("test:s"), w.applied());
        assertTrue(w.fragment().contains("return c.z / c.w;"));
        // the blocks are the program's own: never declared again as plain uniforms
        assertEquals(0, count(w.fragment(), "uniform mat4 iris_ProjMat;"));
        assertEquals(1, count(w.fragment(), "uniform iris_Projection"));
        // 1.21.11: the same blocks, OpenGL's depth
        String gl = VERTEX.replace("$DECLARED", BLOCKS);
        Weaver.Woven old = Weaver.weave(gl, fragment, IrisShape.of("gbuffers_textured", gl, fragment), List.of(stitch("fragment_depth")));
        assertEquals(List.of("test:s"), old.applied());
        assertTrue(old.fragment().contains("return c.z / c.w * 0.5 + 0.5;"));
        // where the fragment shader can't read the matrices, no depth
        assertFalse(IrisShape.of("gbuffers_textured", gl, FRAGMENT).capabilities().contains("fragment_depth"));
    }

    @Test
    void tangentDeclaredOnceInAList() {
        String woven = weave("gbuffers_entities", "layout(location = 12) in vec4 mc_Entity, at_tangent;", "tangent");
        assertEquals(0, count(woven, "in vec4 at_tangent;"));
        assertEquals(1, count(weave("gbuffers_entities", "", "tangent"), "in vec4 at_tangent;"));
    }

    /** The number the overlay keeps the largest of, worked out as its GLSL does, for one colour channel. */
    private static long number(double layer, int primitive, int channel) {
        return ((long) (Math.min(Math.max(layer, 0), 63) * 128 + 0.5) + 1) << 19 | ((primitive >> 1) & 2047L) << 8 | channel;
    }

    @Test
    void overlayKeepsTheLayerThenTheLaterOfADraw() {
        String write = IrisOverlay.write();
        assertTrue(write.contains("((uint(clamp(layer, 0.0, 63.0) * 128.0 + 0.5) + 1u) << 19) | (((uint(gl_PrimitiveID) >> 1) & 2047u) << 8)"), write);
        // a black outline a fraction of a layer over a white map, a dark icon after a bright one, in every channel
        assertTrue(number(20.04, 0, 0) > number(20.0, 0, 255));
        assertTrue(number(20.04, 2, 0) > number(20.04, 0, 255));
        // over an empty number, and in 32 bits
        assertTrue(number(0, 0, 0) > 1);
        assertTrue(number(63, 4095, 255) < 1L << 32);
        // each channel on its own, all decided by the same bits
        for (String channel : List.of("over | c.r", "over | c.g", "over | c.b")) {
            assertEquals(1, count(write, channel));
        }
    }

    @Test
    void overlayAsksNothingNewerThanGlsl330() {
        // imageSize() is GLSL 4.20's: AMD's driver has none in a 3.30 program, whatever extensions it enables
        for (String source : List.of(IrisOverlay.DECLARATION, IrisOverlay.write(), IrisOverlay.TRIAL, IrisOverlayProgram.FRAGMENT)) {
            assertFalse(source.contains("imageSize"), source);
        }
        assertTrue(IrisOverlay.TRIAL.contains(IrisOverlay.write().strip()));
    }
}
