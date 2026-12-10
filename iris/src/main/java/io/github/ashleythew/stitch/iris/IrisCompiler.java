package io.github.ashleythew.stitch.iris;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What compiles a program Iris has finished, for Iris releases that parse it again after patchVanilla.
 *
 * <p>From 1.12 Iris reads each finished program once more with its GLSL parser (to lay out its uniforms and
 * samplers for OpenGL or Vulkan) and prints it again. That parser keeps #version, #extension and #pragma and
 * drops every other directive, so a woven program must reach it preprocessed: its #if decided and its macros
 * expanded, against the extensions of whatever compiles it in the end. Under OpenGL that is the driver,
 * whose extensions Iris reads for shader packs; under Vulkan it is glslang, whose list Iris keeps. Iris's
 * classes are found by name, as everywhere in this module.
 */
final class IrisCompiler {

    /** The class Iris 1.12 added for its second parse; its presence is what this module checks for. */
    private static final String REPARSER = "net/irisshaders/iris/pipeline/transform/vulkan/VulkanShaderPatcher.class";
    private static final String BACKEND = "net.irisshaders.iris.pipeline.GraphicsBackend";
    private static final String GL_MACROS = "net.irisshaders.iris.gl.shader.StandardMacros";
    private static final String VULKAN_EXTENSIONS = "net.irisshaders.iris.vulkan.VulkanShaderExtensions";

    private static final String GL11 = "org.lwjgl.opengl.GL11";
    private static final String GL_SUBGROUP = "GL_KHR_shader_subgroup";
    private static final int GL_SUBGROUP_SUPPORTED_STAGES = 0x9533;
    private static final int GL_SUBGROUP_SUPPORTED_FEATURES = 0x9534;
    private static final int GL_VERTEX_SHADER_BIT = 0x1;
    /** GL_KHR_shader_subgroup's feature bits, lowest first, by the GLSL extension each stands for. */
    private static final String[] SUBGROUP_FEATURES =
        {"basic", "vote", "arithmetic", "ballot", "shuffle", "shuffle_relative", "clustered", "quad"};

    private static volatile Boolean reparses;
    private static volatile Set<String> glExtensions;
    private static volatile Set<String> vulkanExtensions;

    private IrisCompiler() {
    }

    /** Whether this Iris parses a program again after patchVanilla, losing its preprocessor lines. */
    static boolean reparses() {
        Boolean out = reparses;
        if (out == null) {
            out = IrisCompiler.class.getClassLoader().getResource(REPARSER) != null;
            reparses = out;
        }
        return out;
    }

    /** Whether the game draws with Vulkan, where glslang compiles the program. */
    static boolean vulkan() {
        try {
            Method isVulkan = type(BACKEND).getMethod("isVulkan");
            return (Boolean) isVulkan.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("can't tell Iris's graphics backend: " + e, e);
        }
    }

    /** The macros the program's compiler defines itself, beyond its extensions. */
    static Map<String, String> predefined(boolean vulkan) {
        // glslang defines VULKAN when it compiles for Vulkan, as for Minecraft's own shaders
        return vulkan ? Map.of("VULKAN", "100") : Map.of();
    }

    /** The extensions the program's compiler has, each of which GLSL defines as a macro of its name. */
    static Set<String> extensions(boolean vulkan) {
        if (vulkan) {
            Set<String> out = vulkanExtensions;
            if (out == null) {
                try {
                    out = names(type(VULKAN_EXTENSIONS).getField("EXTENSIONS").get(null));
                } catch (ReflectiveOperationException | RuntimeException e) {
                    throw new IllegalStateException("can't read Iris's Vulkan extensions: " + e, e);
                }
                vulkanExtensions = out;
            }
            return out;
        }
        Set<String> out = glExtensions;
        if (out == null) {
            // read from the driver: on the render thread, where Iris builds its programs. Iris names each as the
            // macro it defines for shader packs, MC_ before the extension's own name, which names() takes off
            try {
                out = names(type(GL_MACROS).getMethod("getGlExtensions").invoke(null));
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new IllegalStateException("can't read the driver's GL extensions through Iris: " + e, e);
            }
            if (out.contains(GL_SUBGROUP)) {
                out = withSubgroups(out);
            }
            glExtensions = out;
        }
        return out;
    }

    /**
     * The GL_KHR_shader_subgroup_* GLSL extensions the driver has. OpenGL lists them as one extension,
     * GL_KHR_shader_subgroup, and gives the features it has (each a GLSL extension, and so a macro) in one
     * bitfield and the stages that have them in another. Stitch's subgroup code is in the vertex stage.
     */
    private static Set<String> withSubgroups(Set<String> extensions) {
        int stages;
        int features;
        try {
            Method get = type(GL11).getMethod("glGetInteger", int.class);
            stages = (Integer) get.invoke(null, GL_SUBGROUP_SUPPORTED_STAGES);
            features = (Integer) get.invoke(null, GL_SUBGROUP_SUPPORTED_FEATURES);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("can't read the driver's subgroup features: " + e, e);
        }
        if ((stages & GL_VERTEX_SHADER_BIT) == 0) {
            return extensions;
        }
        Set<String> out = new HashSet<>(extensions);
        for (int i = 0; i < SUBGROUP_FEATURES.length; i++) {
            if ((features & (1 << i)) != 0) {
                out.add(GL_SUBGROUP + "_" + SUBGROUP_FEATURES[i]);
            }
        }
        return Set.copyOf(out);
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, IrisCompiler.class.getClassLoader());
    }

    private static Set<String> names(Object collection) {
        Set<String> out = new HashSet<>();
        for (Object o : (Collection<?>) collection) {
            if (o != null) {
                String name = o.toString();
                out.add(name.startsWith("MC_GL_") ? name.substring("MC_".length()) : name);
            }
        }
        if (!out.isEmpty() && out.stream().noneMatch(n -> n.startsWith("GL_"))) {
            throw new IllegalStateException("no GL_ extension among " + out.size() + " names");
        }
        return Set.copyOf(out);
    }
}
