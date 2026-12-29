package io.github.ashleythew.stitch.iris;

import io.github.ashleythew.stitch.iris.mixin.IrisMixinPlugin;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GLCapabilities;

import java.lang.reflect.Field;

/**
 * What stitches put on the screen in a colour of its own (screen_position with final_color), drawn over the picture
 * the shader pack finished. Such a thing is drawn in the world, so in the shader pack's own picture every pass after
 * that would run over it: tone mapping changes its colours, and anti-aliasing blurs it with the frames before.
 *
 * <p>So the woven program puts it in a texture instead, where the largest number stays, whatever order the graphics
 * card draws in. A pixel has three of 32 bits, one above the other: each has a colour channel in its low 8 bits, and
 * over it what decides between two things at one place, the same in all three, so they come from the same one: the
 * layer, in steps of 1/128, and then the place in the draw, as the later one is in front in Minecraft. When Iris has
 * drawn the last pass into Minecraft's picture, and before any screen, that texture is drawn over it and cleared for
 * the next frame. Nothing here knows one shader pack from another. It needs what OpenGL 4.2 has; without it (macOS), or if anything fails, the
 * texture is a single pixel, or not in the program at all, and the fragment stays in the shader pack's picture.
 * What two draws put in one layer has no order between them here; a stitch gives those layers of their own.
 *
 * <p>An empty number is 1, not 0, so a program knows from the number it replaces whether there is a texture:
 * OpenGL gives 0 outside one. Asking for its size instead takes GLSL 4.20 on some drivers (AMD's), whatever
 * extensions they have, and shader packs are mostly 3.30.
 *
 * <p>This class draws it for Iris to 1.11, with OpenGL itself; for Iris 1.12, OpenGL and Vulkan alike, it is
 * {@link IrisOverlayProgram}, with what Iris draws its own passes with.
 */
public final class IrisOverlay {

    /** An image unit Iris is the least likely to use: it hands them out from 0, and OpenGL 4.2 has eight or more. */
    private static final int UNIT = 7;

    static final String NAME = "stitch_over_picture";
    /** Iris to 1.11 keeps the OpenGL name of Minecraft's picture in its last pass, to know when it changes. */
    private static final String LAST_COLOR = "lastColorTextureId";

    /** What the woven fragment shader declares, extensions first. */
    static final String DECLARATION = """
        #extension GL_ARB_shader_image_load_store : enable
        #extension GL_ARB_shading_language_420pack : enable
        layout(binding = 7, r32ui) uniform uimage2D stitch_over_picture;
        """;

    /** The numbers a pixel has in the texture, which is that many times as high as the screen. */
    static final int PARTS = 3;

    /**
     * Only solid colours: a see-through one would need the picture under it. Layers from 50 up are behind the
     * nearest a graphics card draws, so 13 bits hold them, about as finely as a depth buffer;
     * $DRAWN is the quad's place in its draw.
     */
    private static final String WRITE = """
        if (color.a < 0.999) {
                return false;
            }
            uvec3 c = uvec3(round(clamp(color.rgb, 0.0, 1.0) * 255.0));
            uint over = ((uint(clamp(layer, 0.0, 63.0) * 128.0 + 0.5) + 1u) << 19) | ((($DRAWN) & 2047u) << 8);
            ivec2 at = ivec2(int(gl_FragCoord.x), int(gl_FragCoord.y) * 3);
            imageAtomicMax(stitch_over_picture, at, over | c.r);
            imageAtomicMax(stitch_over_picture, at + ivec2(0, 1), over | c.g);
            return imageAtomicMax(stitch_over_picture, at + ivec2(0, 2), over | c.b) != 0u;
        """;

    private static final String DRAWN = "uint(gl_PrimitiveID) >> 1";

    /** Vulkan promises no number outside a texture; its GLSL is always new enough to ask for the size. */
    private static final String SIZED = """
        if (imageSize(stitch_over_picture).x <= 1) {
                return false;
            }
        """;

    /** What the woven programs do with the texture, in the oldest GLSL Iris hands over. */
    static final String TRIAL = "#version 330 core\n" + DECLARATION
        + "out vec4 result;\nbool take(vec4 color, float layer) {\n    " + WRITE.replace("$DRAWN", DRAWN).strip()
        + "\n}\nvoid main() {\n    if (take(vec4(1.0), 0.0)) {\n        discard;\n    }\n    result = vec4(1.0);\n}\n";

    private static final String VERTEX = """
        #version 330 core
        void main() {
            gl_Position = vec4(vec2(gl_VertexID & 1, gl_VertexID >> 1) * 4.0 - 1.0, 0.0, 1.0);
        }
        """;

    private static final String FRAGMENT = """
        #version 330 core
        uniform usampler2D overlay;
        out vec4 color;
        void main() {
            ivec2 at = ivec2(int(gl_FragCoord.x), int(gl_FragCoord.y) * 3);
            uint r = texelFetch(overlay, at, 0).r;
            if (r <= 1u) {
                discard;
            }
            uint g = texelFetch(overlay, at + ivec2(0, 1), 0).r;
            uint b = texelFetch(overlay, at + ivec2(0, 2), 0).r;
            color = vec4(uvec3(r, g, b) & 255u, 255.0) / 255.0;
        }
        """;

    private static boolean looked;
    private static boolean able;
    /** A program with the overlay in it has been woven, so there may be something to draw. */
    private static boolean wanted;

    private static int program;
    private static int vertexArray;
    private static int texture;
    private static int clearing;
    private static int drawing;
    private static int width;
    private static int height;

    private IrisOverlay() {
    }

    /** Whether programs woven now may use the overlay. On the render thread, where Iris builds its programs. */
    static boolean available() {
        if (!looked) {
            looked = true;
            able = able();
        }
        wanted |= able;
        return able;
    }

    private static boolean able() {
        try {
            if (!known()) {
                IrisWeaving.LOG.info("This Iris isn't one Stitch can draw over: what stitches put on the screen goes in the shader pack's picture");
                return false;
            }
            if (IrisCompiler.reparses() && IrisCompiler.vulkan()) {
                // Iris asks Vulkan for what the overlay needs, for shader packs
                return true;
            }
            GLCapabilities gl = GL.getCapabilities();
            // Minecraft asks for an older OpenGL than the driver has, and some give exactly that: what newer ones
            // brought is then there as extensions, by the same names
            boolean has = gl.GL_ARB_shader_image_load_store && gl.GL_ARB_shading_language_420pack && gl.GL_ARB_texture_storage;
            return has && GL11C.glGetInteger(GL42C.GL_MAX_IMAGE_UNITS) > UNIT && compiles();
        } catch (IllegalStateException | LinkageError e) {
            // no OpenGL here: a test, or a renderer of another kind
            return false;
        }
    }

    /**
     * Whether the driver compiles what the overlay adds to a program, tried on its own: in the program, a driver that
     * won't would have Iris turn the shader pack off.
     */
    private static boolean compiles() {
        try {
            GL20C.glDeleteShader(shader(GL20C.GL_FRAGMENT_SHADER, TRIAL));
            if (IrisOverlayProgram.present()) {
                GL20C.glDeleteShader(shader(GL20C.GL_FRAGMENT_SHADER, IrisOverlayProgram.FRAGMENT));
            }
            return true;
        } catch (IllegalStateException e) {
            IrisWeaving.LOG.info("The graphics driver doesn't compile what draws over the shader pack's picture, so what stitches put on the screen stays in it: {}", e.getMessage());
            return false;
        }
    }

    /** The body of the woven programs' function that puts a colour in the texture, or says that it can't. */
    static String write() {
        if (IrisCompiler.reparses() && IrisCompiler.vulkan()) {
            // Vulkan numbers primitives for the fragments only where it has geometry shaders (not on macOS)
            return SIZED + WRITE.replace("$DRAWN", IrisOverlayProgram.numbersPrimitives() ? DRAWN : "0u");
        }
        return WRITE.replace("$DRAWN", DRAWN);
    }

    /**
     * Whether this Iris is one of the two kinds the overlay works with. To 1.11 it leaves an image it doesn't know
     * alone; from 1.12 it turns the shader pack off over one, so there Stitch must be able to tell it of the overlay.
     */
    private static boolean known() {
        if (IrisCompiler.reparses() || IrisOverlayProgram.present()) {
            return IrisOverlayProgram.present() && IrisCompiler.reparses() && IrisOverlayProgram.hooked();
        }
        for (String name : new String[] {"net.irisshaders.iris.pipeline.FinalPassRenderer", "net.coderbot.iris.postprocess.FinalPassRenderer"}) {
            Class<?> finalPass = find(name);
            if (finalPass != null) {
                try {
                    finalPass.getDeclaredField(LAST_COLOR);
                    return IrisMixinPlugin.applied(name);
                } catch (NoSuchFieldException e) {
                    return false;
                }
            }
        }
        return false;
    }

    static Class<?> find(String name) {
        try {
            return Class.forName(name, false, IrisOverlay.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /** Iris has drawn the shader pack's last pass: the overlay goes over it, and is made ready for the next frame. */
    public static void draw(Object finalPass) {
        if (!wanted || !able) {
            return;
        }
        if (IrisOverlayProgram.present()) {
            able = IrisOverlayProgram.draw(finalPass);
            return;
        }
        try (State ignored = new State()) {
            // what isn't Stitch's to answer for stays Iris's to report
            while (GL11C.glGetError() != GL11C.GL_NO_ERROR) {
                Thread.onSpinWait();
            }
            int main = mainTexture(finalPass);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
            GL33C.glBindSampler(0, 0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, main);
            int w = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_WIDTH);
            int h = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_HEIGHT);
            GL11C.glDisable(GL11C.GL_BLEND);
            GL11C.glDisable(GL11C.GL_DEPTH_TEST);
            GL11C.glDisable(GL11C.GL_CULL_FACE);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glDisable(GL11C.GL_STENCIL_TEST);
            GL11C.glDisable(GL30C.GL_FRAMEBUFFER_SRGB);
            GL11C.glColorMask(true, true, true, true);
            GL11C.glPolygonMode(GL11C.GL_FRONT_AND_BACK, GL11C.GL_FILL);
            if (program == 0) {
                program = program();
                vertexArray = GL30C.glGenVertexArrays();
                clearing = GL30C.glGenFramebuffers();
                drawing = GL30C.glGenFramebuffers();
            }
            if (w == width && h == height) {
                GL42C.glMemoryBarrier(GL42C.GL_TEXTURE_FETCH_BARRIER_BIT | GL42C.GL_FRAMEBUFFER_BARRIER_BIT);
                GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, drawing);
                GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, main, 0);
                GL11C.glViewport(0, 0, w, h);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
                GL20C.glUseProgram(program);
                GL30C.glBindVertexArray(vertexArray);
                GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
            } else {
                resize(w, h);
            }
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, clearing);
            GL30C.glClearBufferuiv(GL11C.GL_COLOR, 0, new int[] {1, 0, 0, 0});
            // the programs' next writes come after the clear
            GL42C.glMemoryBarrier(GL42C.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
            GL42C.glBindImageTexture(UNIT, texture, 0, false, 0, GL42C.GL_READ_WRITE, GL30C.GL_R32UI);
            int error = GL11C.glGetError();
            if (error != GL11C.GL_NO_ERROR) {
                throw new IllegalStateException("OpenGL error " + error);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            IrisWeaving.LOG.warn("Couldn't draw over the shader pack's picture, so what stitches put on the screen stays in it: {}", e.toString());
            able = false;
            // an image that isn't there gives 0: the woven programs see that and draw as without the overlay
            GL42C.glBindImageTexture(UNIT, 0, 0, false, 0, GL42C.GL_READ_WRITE, GL30C.GL_R32UI);
        }
    }

    /** The texture made the size of the screen's; until then the programs have none, and use none. */
    private static void resize(int w, int h) {
        if (texture != 0) {
            GL11C.glDeleteTextures(texture);
        }
        texture = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GL42C.glTexStorage2D(GL11C.GL_TEXTURE_2D, 1, GL30C.GL_R32UI, w, h * PARTS);
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, clearing);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, texture, 0);
        width = w;
        height = h;
    }

    private static int program() {
        int vertex = shader(GL20C.GL_VERTEX_SHADER, VERTEX);
        int fragment = shader(GL20C.GL_FRAGMENT_SHADER, FRAGMENT);
        int out = GL20C.glCreateProgram();
        GL20C.glAttachShader(out, vertex);
        GL20C.glAttachShader(out, fragment);
        GL20C.glLinkProgram(out);
        GL20C.glDeleteShader(vertex);
        GL20C.glDeleteShader(fragment);
        if (GL20C.glGetProgrami(out, GL20C.GL_LINK_STATUS) == GL11C.GL_FALSE) {
            throw new IllegalStateException(GL20C.glGetProgramInfoLog(out));
        }
        // its one sampler reads texture unit 0, which a uniform is until it is set
        return out;
    }

    private static int shader(int type, String source) {
        int out = GL20C.glCreateShader(type);
        GL20C.glShaderSource(out, source);
        GL20C.glCompileShader(out);
        if (GL20C.glGetShaderi(out, GL20C.GL_COMPILE_STATUS) == GL11C.GL_FALSE) {
            String log = GL20C.glGetShaderInfoLog(out);
            GL20C.glDeleteShader(out);
            throw new IllegalStateException(log);
        }
        return out;
    }

    /** Minecraft's picture, which the last pass was drawn into. */
    private static int mainTexture(Object finalPass) throws ReflectiveOperationException {
        Field last = finalPass.getClass().getDeclaredField(LAST_COLOR);
        last.setAccessible(true);
        return last.getInt(finalPass);
    }

    /** What the drawing above changes, put back as it was: Minecraft and Iris remember what they set. */
    private static final class State implements AutoCloseable {
        private static final int[] SWITCHES = {GL11C.GL_BLEND, GL11C.GL_DEPTH_TEST, GL11C.GL_CULL_FACE,
            GL11C.GL_SCISSOR_TEST, GL11C.GL_STENCIL_TEST, GL30C.GL_FRAMEBUFFER_SRGB};

        private final boolean[] on = new boolean[SWITCHES.length];
        private final int read = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        private final int draw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        private final int used = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        private final int array = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
        private final int unit = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        private final int bound;
        private final int sampler;
        private final int polygons = GL11C.glGetInteger(GL11C.GL_POLYGON_MODE);
        private final int[] viewport = new int[4];
        private final int[] mask = new int[4];

        State() {
            for (int i = 0; i < SWITCHES.length; i++) {
                on[i] = GL11C.glIsEnabled(SWITCHES[i]);
            }
            GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, viewport);
            GL11C.glGetIntegerv(GL11C.GL_COLOR_WRITEMASK, mask);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
            bound = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            sampler = GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
        }

        @Override
        public void close() {
            for (int i = 0; i < SWITCHES.length; i++) {
                if (on[i]) {
                    GL11C.glEnable(SWITCHES[i]);
                } else {
                    GL11C.glDisable(SWITCHES[i]);
                }
            }
            GL11C.glPolygonMode(GL11C.GL_FRONT_AND_BACK, polygons);
            GL11C.glColorMask(mask[0] != 0, mask[1] != 0, mask[2] != 0, mask[3] != 0);
            GL11C.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            GL30C.glBindVertexArray(array);
            GL20C.glUseProgram(used);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, bound);
            GL33C.glBindSampler(0, sampler);
            GL13C.glActiveTexture(unit);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, read);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, draw);
        }
    }
}
