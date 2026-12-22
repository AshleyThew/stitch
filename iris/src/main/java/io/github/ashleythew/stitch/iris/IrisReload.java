package io.github.ashleythew.stitch.iris;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Reloads Iris's shader pack after resource packs change, while a pack's pipeline is built, by reflection
 * (nothing in this module compiles against Iris). Iris 1.6 lives in net.coderbot.iris and 1.7+ in
 * net.irisshaders.iris.
 */
final class IrisReload {

    private static final String[] CLASSES = {"net.irisshaders.iris.Iris", "net.coderbot.iris.Iris"};

    private static volatile Class<?> irisClass;

    private IrisReload() {
    }

    /**
     * Whether a shader pack's pipeline is built right now. With none (the title screen) there is nothing to
     * reload: the next pipeline Iris builds weaves the current stitches anyway.
     */
    static boolean active() {
        Class<?> iris = irisClass();
        if (iris == null) {
            return false;
        }
        try {
            Method quick = iris.getMethod("isPackInUseQuick");
            return Boolean.TRUE.equals(quick.invoke(null));
        } catch (NoSuchMethodException e) {
            // older Iris: a pack is loaded and a pipeline built (with no pack loaded, a pipeline is vanilla's)
            try {
                Object pack = iris.getMethod("getCurrentPack").invoke(null);
                return pack instanceof Optional<?> opt && opt.isPresent() && pipelineBuilt(iris);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return false;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Whether Iris has a pipeline built; true if that can't be read, leaving the loaded pack to decide. */
    private static boolean pipelineBuilt(Class<?> iris) {
        try {
            Object manager = iris.getMethod("getPipelineManager").invoke(null);
            return manager == null || manager.getClass().getMethod("getPipelineNullable").invoke(manager) != null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    /** Reloads Iris's shader pack so its programs are woven with the new stitches. */
    static void reload() {
        Class<?> iris = irisClass();
        if (iris == null) {
            return;
        }
        try {
            iris.getMethod("reload").invoke(null);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            IrisWeaving.LOG.warn("couldn't reload Iris after resource pack change: {}", cause.toString());
        } catch (ReflectiveOperationException | RuntimeException e) {
            IrisWeaving.LOG.warn("couldn't reload Iris after resource pack change: {}", e.toString());
        }
    }

    private static Class<?> irisClass() {
        Class<?> cached = irisClass;
        if (cached != null) {
            return cached;
        }
        ClassLoader loader = IrisReload.class.getClassLoader();
        for (String name : CLASSES) {
            try {
                cached = Class.forName(name, false, loader);
                irisClass = cached;
                return cached;
            } catch (ClassNotFoundException ignored) {
            }
        }
        return null;
    }
}
