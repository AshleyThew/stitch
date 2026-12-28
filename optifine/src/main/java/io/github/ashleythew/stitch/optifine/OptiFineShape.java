package io.github.ashleythew.stitch.optifine;

import io.github.ashleythew.stitch.core.Glsl;
import io.github.ashleythew.stitch.core.ProgramShape;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How OptiFine's programs read what stitches need. OptiFine turns a shader pack's fixed-function names
 * into Minecraft's own vertex attributes (gl_Vertex becomes vaPosition, gl_Color vaColor...) before
 * Stitch sees the text, so these are the names to read.
 */
public final class OptiFineShape {

    /** The names shader packs give the albedo sampler; OptiFine renames "texture" to gtexture. */
    private static final List<String> ALBEDO = List.of("gtexture", "tex", "texture");

    /**
     * A point on the screen in front of the world: shader packs draw in OpenGL's depth, nearest at -1, and a
     * layer is drawn a little nearer than the one under it.
     */
    static final String SCREEN = "return vec4(p, -0.999 - 0.00002 * layer, 1.0);";

    /**
     * Until 1.20.5 Minecraft puts the camera's rotation into each entity vertex, so positions are in view
     * space; set by the loader's mod for its Minecraft version.
     */
    private static volatile boolean viewSpace = false;

    private OptiFineShape() {
    }

    public static void viewSpace(boolean value) {
        viewSpace = value;
    }

    private static final Pattern LOCATION_0 = Pattern.compile("layout\\s*\\(\\s*location\\s*=\\s*0\\s*\\)\\s*out\\s+vec4\\s+(\\w+)\\s*;");
    private static final Pattern ANY_OUT = Pattern.compile("(?m)^\\s*out\\s+vec4\\s+(\\w+)\\s*;");
    private static final Pattern OUT_COLOR_0 = Pattern.compile("\\bout\\s+vec4\\s+outColor0\\s*;");
    private static final Pattern FRAG_DATA_0 = Pattern.compile("\\bgl_FragData\\s*\\[\\s*0\\s*\\]");
    private static final Pattern FRAG_COLOR = Pattern.compile("\\bgl_FragColor\\b");

    /**
     * The fragment shader's first colour output: the vec4 at location 0, gl_FragData[0], gl_FragColor, or its only
     * vec4 output; null where it can't be told.
     */
    static String colourOutput(String fragment) {
        java.util.regex.Matcher m = LOCATION_0.matcher(fragment);
        if (m.find()) {
            return m.group(1);
        }
        // OptiFine's naming: outColorN is the Nth buffer of the program's RENDERTARGETS (or DRAWBUFFERS)
        if (OUT_COLOR_0.matcher(fragment).find()) {
            return "outColor0";
        }
        if (FRAG_DATA_0.matcher(fragment).find()) {
            return "gl_FragData[0]";
        }
        if (FRAG_COLOR.matcher(fragment).find()) {
            return "gl_FragColor";
        }
        m = ANY_OUT.matcher(fragment);
        if (m.find()) {
            String name = m.group(1);
            return m.find() ? null : name;
        }
        return null;
    }

    static ProgramShape of(String program, String source, boolean vertex) {
        ProgramShape shape = new ProgramShape();
        // what the program declares, read from its tokens: a shader pack may declare several names at once
        // ("uniform mat4 gbufferModelView, gbufferModelViewInverse;"), over lines, with sizes or qualifiers
        List<Glsl.Token> tokens = Glsl.tokens(source);
        String[][] inputs = {{"position", "vaPosition"}, {"uv", "vaUV0"}, {"color", "vaColor"},
            {"normal", "vaNormal"}, {"light", "vaUV2"}, {"overlay", "vaUV1"}};
        for (String[] in : inputs) {
            // only the vertex shader has inputs; the fragment shader's shape needs none of them
            if (!vertex || Pattern.compile("\\b(in|attribute)\\s+\\w+\\s+" + in[1] + "\\s*;").matcher(source).find()) {
                shape.input(in[0], in[1]);
            }
        }
        String sampler = ALBEDO.stream()
            .filter(s -> Glsl.declaresUniform(tokens, s))
            .findFirst().orElse("gtexture");
        boolean shadow = program.equals("shadow") || program.startsWith("shadow_");
        shape.albedo(sampler, Set.of("texture", "texture2D"))
            // Minecraft's own buffers, drawn in GL: four vertices a quad, from the draw's start
            .corner("(gl_VertexID % 4)")
            .vertexIndex("gl_VertexID")
            .inScreen("false")
            // varyings are matched by name, no layout locations
            .layouts(false)
            // the size shader packs draw the world at
            .uniform("screen_size", "vec2(viewWidth, viewHeight)", "viewWidth", "uniform float viewWidth;\nuniform float viewHeight;");
        if (OptiFineClock.available()) {
            shape.uniform("game_time", OptiFineClock.UNIFORM, OptiFineClock.UNIFORM, "uniform float " + OptiFineClock.UNIFORM + ";").worldTime();
        } else {
            // shader packs' clock, in seconds: a Minecraft day is 1200 of them
            shape.uniform("game_time", "fract(frameTimeCounter / 1200.0)", "frameTimeCounter", "uniform float frameTimeCounter;");
        }
        String view = shadow ? "shadowModelView" : "gbufferModelView";
        if (vertex && !Glsl.declaresUniform(tokens, view)) {
            shape.preamble("uniform mat4 " + view + ";\n");
        }
        if (!shadow) {
            // the camera's turn, which the shader pack is told; and the screen, which only the main pass draws
            shape.viewRotation("mat3(gbufferModelView)").screenPosition(SCREEN);
            // a stitch's own colour over the one the shader pack lit, at the end of main (its other outputs as
            // it wrote them): written to the program's first colour output, whatever the shader pack named it
            String colour = vertex ? null : colourOutput(source);
            if (colour != null) {
                shape.finalColor(colour + " = $C;", true);
            }
        }
        if (viewSpace) {
            // the world's up, turned by the camera that drew this pass
            shape.orientation("normalize(" + view + "[1].xyz)", "1.0");
        } else {
            shape.orientation("vec3(0.0, 1.0, 0.0)", "1.0").modelSpace();
        }
        if (vertex) {
            // OptiFine gives entity vertices the quad's tangent as at_tangent, where a program declares it
            boolean declared = Glsl.declaresInput(tokens, "at_tangent");
            String keyword = Pattern.compile("\\battribute\\s").matcher(source).find() ? "attribute" : "in";
            shape.tangent("at_tangent", declared ? null : keyword + " vec4 at_tangent;");
            // a quad's corners shared by subgroup shuffles, where the program's GLSL can enable them
            java.util.regex.Matcher version = Pattern.compile("#version\\s+(\\d+)").matcher(source);
            if (version.find() && Integer.parseInt(version.group(1)) >= 140
                && Pattern.compile("\\bin\\s+vec3\\s+vaPosition\\s*;").matcher(source).find()
                && Pattern.compile("\\bin\\s+vec2\\s+vaUV0\\s*;").matcher(source).find()) {
                shape.quadCorners("vaPosition", "vaUV0", "gl_VertexID",
                    "#extension GL_KHR_shader_subgroup_basic : enable\n#extension GL_KHR_shader_subgroup_shuffle : enable");
            }
        }
        if (shadow) {
            shape.shadow();
        } else {
            // OptiFine projects Minecraft's buffers by Minecraft's matrices, under its own names, into
            // OpenGL's depth; both shaders are told, so a stitch sees the same capabilities in each
            shape.fragmentPosition().fragmentDepth(
                "vec4 c = projectionMatrix * modelViewMatrix * vec4(p, 1.0);\n    return c.z / c.w * 0.5 + 0.5;",
                "uniform mat4 projectionMatrix;\nuniform mat4 modelViewMatrix;");
        }
        return shape;
    }
}
