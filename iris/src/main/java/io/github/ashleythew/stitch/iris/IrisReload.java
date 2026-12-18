package io.github.ashleythew.stitch.iris;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Reloads Iris's shader pack after resource packs change, by reflection (nothing in this module compiles
 * against Iris). Iris 1.6 lives in net.coderbot.iris and 1.7+ in net.irisshaders.iris.
 */
final class IrisReload {

    private static final String[] CLASSES = {"net.irisshaders.iris.Iris", "net.coderbot.iris.Iris"};

    private static volatile Class<?> irisClass;

    private IrisReload() {
    }

    /** Whether Iris currently has a shader pack pipeline built and active. */
    static boolean active() {
        Class<?> iris = irisClass();
        if (iris == null) {
            return false;
        }
        try {
            Method quick = iris.getMethod("isPackInUseQuick");
            return Boolean.TRUE.equals(quick.invoke(null));
        } catch (NoSuchMethodException e) {
            try {
                Object pack = iris.getMethod("getCurrentPack").invoke(null);
                return pack instanceof Optional<?> opt && opt.isPresent();
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return false;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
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
