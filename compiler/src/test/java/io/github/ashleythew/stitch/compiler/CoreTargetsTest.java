package io.github.ashleythew.stitch.compiler;

import io.github.ashleythew.stitch.core.Stitch;
import io.github.ashleythew.stitch.core.Weaver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreTargetsTest {

    /** A text vertex shader as 1.21.6 to 26.1 have it: matrices in blocks, no Globals of its own. */
    private static final String TEXT_VSH = """
        #version 330

        #moj_import <minecraft:fog.glsl>
        #moj_import <minecraft:dynamictransforms.glsl>
        #moj_import <minecraft:projection.glsl>

        in vec3 Position;
        in vec4 Color;
        in vec2 UV0;
        in ivec2 UV2;

        out vec4 vertexColor;
        out vec2 texCoord0;

        void main() {
            gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
            vertexColor = Color;
            texCoord0 = UV0;
        }
        """;
    private static final String TEXT_FSH = """
        #version 330

        uniform sampler2D Sampler0;

        in vec4 vertexColor;
        in vec2 texCoord0;

        out vec4 fragColor;

        void main() {
            vec4 color = texture(Sampler0, texCoord0) * vertexColor;
            fragColor = color;
        }
        """;

    private static Weaver.Woven weave(int format) {
        Stitch stitch = Stitch.read("test:hud", """
            {"format": 1, "targets": ["text_world"], "vertex": "test:v.glsl", "uniforms": ["screen_size"],
             "uses": ["screen_position"]}
            """, Map.of("test:v.glsl", """
            void stitch_vertex(inout StitchVertex v) {
            #ifdef STITCH_HAS_SCREEN_POSITION
                stitch_set_screen_position(vec2(-1.0) + 2.0 * vec2(16.0) / stitch_screen_size, 40.0);
            #endif
            }
            """)::get);
        return Weaver.weave(TEXT_VSH, TEXT_FSH, CoreTargets.shape("text_world", "rendertype_text", format, TEXT_VSH, TEXT_FSH),
            List.of(stitch));
    }

    /** The clip depth a screen position body gives a layer, read from its "a +/- b * layer". */
    private static double depth(String body, double layer) {
        Matcher m = Pattern.compile("vec4\\(p, (-?[0-9.]+) ([+-]) ([0-9.]+) \\* layer, 1\\.0\\)").matcher(body);
        assertTrue(m.find(), body);
        double step = Double.parseDouble(m.group(3));
        return Double.parseDouble(m.group(1)) + (m.group(2).equals("+") ? step : -step) * layer;
    }

    @Test
    void screenLayersStayInsideTheClipVolume() {
        // a stitch's layers keep their order and stay drawn: 0 to 49 in either depth direction, as under Iris
        for (int layer = 0; layer < 50; layer++) {
            double standard = depth(CoreTargets.SCREEN, layer);
            double reversed = depth(CoreTargets.SCREEN_REVERSED, layer);
            assertTrue(standard > -1.0 && standard < -0.99, "layer " + layer + " at " + standard);
            assertTrue(reversed < 1.0 && reversed > 0.99, "layer " + layer + " at " + reversed);
            assertTrue(depth(CoreTargets.SCREEN, layer + 1) < standard, "a higher layer is nearer");
            assertTrue(depth(CoreTargets.SCREEN_REVERSED, layer + 1) > reversed, "a higher layer is nearer");
        }
        // and the woven shaders use them
        assertTrue(weave(75).vertex().contains(CoreTargets.SCREEN.substring("return ".length())));
        assertTrue(weave(88).vertex().contains(CoreTargets.SCREEN_REVERSED.substring("return ".length())));
    }

    @Test
    void textReadsTheScreenSizeFromGlobalsFromOneTwentyOneSix() {
        // 1.21.6 to 26.1 (formats 63 to 87): OpenGL binds Globals to the text shader once it declares it
        for (int format : new int[]{63, 75, 84}) {
            Weaver.Woven woven = weave(format);
            assertTrue(woven.vertex().contains("#moj_import <minecraft:globals.glsl>"), "format " + format);
            assertTrue(woven.vertex().contains("#define stitch_screen_size (ScreenSize)"), "format " + format);
        }
        // 1.21.2 to 1.21.5 have no Globals: the screen's size is still worked out from the projection
        Weaver.Woven older = weave(55);
        assertTrue(older.vertex().contains("#define stitch_screen_size (" + CoreTargets.SCREEN_GUESS + ")"));
        assertEquals(-1, older.vertex().indexOf("globals.glsl"));
    }
}
