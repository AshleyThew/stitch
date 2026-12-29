package io.github.ashleythew.stitch.iris;

import io.github.ashleythew.stitch.iris.mixin.IrisMixinPlugin;
import org.lwjgl.opengl.GL42C;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * {@link IrisOverlay} for Iris 1.12, which draws with OpenGL or Vulkan. The texture is one of Iris's own images,
 * and what draws it over the finished picture is a program like the one Iris copies the picture with for a shader
 * pack that has no last pass, so Iris binds it, and keeps the order of writing and reading, for either. Its classes
 * are found by name, as everywhere in this module.
 */
public final class IrisOverlayProgram {

    private static final String IRIS = "net.irisshaders.iris.";
    private static final String SAMPLERS = IRIS + "samplers.ProgramSamplers";
    private static final String FINAL_PASS = IRIS + "pipeline.FinalPassRenderer";
    private static final String PROGRAM = "stitch_overlay";

    private static final String VERTEX = """
        #version 330
        in vec3 Position;
        void main() {
            gl_Position = vec4(Position.xy * 2.0 - 1.0, 0.0, 1.0);
        }
        """;

    /**
     * Takes each pixel out of the texture as it draws it, so the next frame starts with an empty one. A new texture
     * is all 0, which the woven programs take for none: they use it from the second frame.
     */
    static final String FRAGMENT = """
        #version 330
        #extension GL_ARB_shader_image_load_store : enable
        #extension GL_ARB_shading_language_420pack : enable
        layout(r32ui) uniform uimage2D stitch_over_picture;
        layout(location = 0) out vec4 color;
        void main() {
            ivec2 at = ivec2(int(gl_FragCoord.x), int(gl_FragCoord.y) * 3);
            uint r = imageAtomicExchange(stitch_over_picture, at, 1u);
            uint g = imageAtomicExchange(stitch_over_picture, at + ivec2(0, 1), 1u);
            uint b = imageAtomicExchange(stitch_over_picture, at + ivec2(0, 2), 1u);
            if (r <= 1u) {
                discard;
            }
            color = vec4(float(r & 255u), float(g & 255u), float(b & 255u), 255.0) / 255.0;
        }
        """;

    /** Iris's last pass of each shader pack it has loaded, and the program that draws the overlay after it. */
    private static final Map<Object, Object> PROGRAMS = new WeakHashMap<>();
    /** The same one for every program: Iris keeps one binding for each. */
    private static final Supplier<Object> IMAGE = () -> IrisOverlayProgram.image;

    /** Never null once a program was told of it; a single pixel, which the woven programs don't use, until it can be drawn. */
    private static Object image;
    private static int width;
    private static int height;

    private IrisOverlayProgram() {
    }

    /** Whether this Iris keeps a list of what each program samples and writes to, as from 1.12. */
    static boolean present() {
        return IrisOverlay.find(SAMPLERS) != null;
    }

    /** Whether Vulkan was asked for geometry shaders, which gl_PrimitiveID in a fragment shader comes with. */
    static boolean numbersPrimitives() {
        try {
            Class<?> features = type("vulkan.VulkanShaderFeatures");
            Field geometry = features.getField("GEOMETRY");
            return (Boolean) features.getMethod("isSupported", geometry.getType()).invoke(null, geometry.get(null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    static boolean hooked() {
        return IrisOverlay.find(FINAL_PASS) != null && IrisMixinPlugin.applied(SAMPLERS) && IrisMixinPlugin.applied(FINAL_PASS);
    }

    /** Iris is about to check that it knows every image a program writes to: it is told of the overlay's. */
    public static void register(Object samplers) {
        try {
            if (!(Boolean) samplers.getClass().getMethod("hasImage", String.class).invoke(samplers, IrisOverlay.NAME)) {
                return;
            }
            if (image == null) {
                resize(1, 1);
            }
            samplers.getClass().getMethod("addImage", Supplier.class, type("gl.texture.InternalTextureFormat"), String.class)
                .invoke(samplers, IMAGE, format(), IrisOverlay.NAME);
        } catch (ReflectiveOperationException | RuntimeException e) {
            IrisWeaving.LOG.warn("Couldn't tell Iris of the texture stitches draw on the screen with: {}", reason(e));
        }
    }

    /** Iris has made a shader pack's last pass. The program is made now, before Iris lays out what all of them use. */
    public static void prepare(Object finalPass) {
        if (!present() || !IrisOverlay.available()) {
            return;
        }
        try {
            Field field = finalPass.getClass().getDeclaredField("pipeline");
            field.setAccessible(true);
            Object pipeline = field.get(finalPass);
            Object samplers = pipeline.getClass().getMethod("getPackSamplers").invoke(pipeline);
            Class<?> builders = type("targets.ColorAttachmentPlan$Builder");
            Object builder = builders.getConstructor().newInstance();
            builders.getMethod("program", String.class, int[].class, Set.class).invoke(builder, PROGRAM, new int[] {0}, Set.of());
            Object plan = builders.getMethod("build", int.class).invoke(builder, 1);
            Object outputs = plan.getClass().getMethod("program", String.class).invoke(plan, PROGRAM);
            Class<?> stage = type("pipeline.transform.PatchShaderType");
            Map<Object, String> sources = Map.of(stage.getField("VERTEX").get(null), VERTEX, stage.getField("FRAGMENT").get(null), FRAGMENT);
            Object program = type("pipeline.programs.CompositeProgram")
                .getConstructor(type("samplers.PackSamplers"), String.class, Map.class, type("targets.ColorAttachmentPlan$Program"), List.class)
                .newInstance(samplers, PROGRAM, sources, outputs, Collections.singletonList(null));
            PROGRAMS.put(finalPass, program);
            // told of its image by the hook on this method
            Object own = program.getClass().getMethod("getSamplers").invoke(program);
            own.getClass().getMethod("finish").invoke(own);
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed(e);
        }
    }

    /** The overlay over the picture the last pass drew. Whether it can go on being used. */
    static boolean draw(Object finalPass) {
        Object program = PROGRAMS.get(finalPass);
        if (program == null) {
            return true;
        }
        try {
            Object view = picture();
            Class<?> views = Class.forName("com.mojang.renderpearl.api.textures.GpuTextureView");
            int w = (Integer) views.getMethod("getWidth", int.class).invoke(view, 0);
            int h = (Integer) views.getMethod("getHeight", int.class).invoke(view, 0);
            if (w != width || h != height) {
                resize(w, h);
                return true;
            }
            boolean vulkan = IrisCompiler.vulkan();
            if (!vulkan) {
                GL42C.glMemoryBarrier(GL42C.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
            }
            Class<?> viewport = type("gl.framebuffer.ViewportData");
            program.getClass().getMethod("draw", List.class, viewport, long.class, long.class)
                .invoke(program, List.of(view), viewport.getMethod("defaultValue").invoke(null), 0L, 0L);
            if (!vulkan) {
                GL42C.glMemoryBarrier(GL42C.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed(e);
            return false;
        }
    }

    public static void destroy(Object finalPass) {
        Object program = PROGRAMS.remove(finalPass);
        if (program != null) {
            try {
                program.getClass().getMethod("destroy").invoke(program);
            } catch (ReflectiveOperationException | RuntimeException e) {
                IrisWeaving.LOG.warn("Couldn't remove the program that draws over the shader pack's picture: {}", reason(e));
            }
        }
    }

    private static void failed(Exception e) {
        IrisWeaving.LOG.warn("Couldn't draw over the shader pack's picture, so what stitches put on the screen stays in it: {}", reason(e));
        PROGRAMS.clear();
        try {
            resize(1, 1);
        } catch (ReflectiveOperationException | RuntimeException again) {
            IrisWeaving.LOG.warn("Couldn't empty the texture stitches draw on the screen with: {}", reason(again));
        }
    }

    /** Minecraft's picture, which the last pass was drawn into. Iris 1.12 is only for a Minecraft with its own names. */
    private static Object picture() throws ReflectiveOperationException {
        Object minecraft = Class.forName("net.minecraft.client.Minecraft").getMethod("getInstance").invoke(null);
        Object renderer = minecraft.getClass().getField("gameRenderer").get(minecraft);
        Object target = renderer.getClass().getMethod("mainRenderTarget").invoke(renderer);
        return target.getClass().getMethod("getColorTextureView").invoke(target);
    }

    /** A new, empty image for a screen of this size, or of a single pixel. Iris removes the one before it once no frame uses it. */
    private static void resize(int w, int h) throws ReflectiveOperationException {
        Object backend = type("Iris").getMethod("getRenderBackend").invoke(null);
        Class<?> textures = type("gl.texture.TextureType");
        Object format = format();
        Class<?> formats = Class.forName("com.mojang.renderpearl.api.GpuFormat");
        Object made = type("backend.RenderBackend")
            .getMethod("createImage", String.class, textures, formats, int.class, int.class, int.class, boolean.class)
            .invoke(backend, IrisOverlay.NAME, textures.getField("TEXTURE_2D").get(null),
                format.getClass().getMethod("toGpuFormat").invoke(format), w, w == 1 ? h : h * IrisOverlay.PARTS, 1, true);
        Object before = image;
        image = made;
        width = w;
        height = h;
        if (before != null) {
            type("backend.IrisImage").getMethod("close").invoke(before);
        }
    }

    private static Object format() throws ReflectiveOperationException {
        return type("gl.texture.InternalTextureFormat").getField("R32UI").get(null);
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(IRIS + name, true, IrisOverlayProgram.class.getClassLoader());
    }

    private static String reason(Exception e) {
        return String.valueOf(e.getCause() == null ? e : e.getCause());
    }
}
