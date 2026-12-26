package io.github.ashleythew.stitch.minecraft;

import io.github.ashleythew.stitch.core.Stitch;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The resource pack readers the Stitch jar carries, one for each way a game names Minecraft's code and
 * lists its resources: minecraft.&lt;variant&gt;.Stitches. Only the running game's is ever loaded, since the
 * others name classes and methods it doesn't have.
 */
public final class Readers {

    private Readers() {
    }

    /** The world's game time in ticks, by a variant's names (see Clock). */
    public static LongSupplier clock(String variant) {
        Method ticks;
        try {
            ticks = Class.forName(Readers.class.getPackageName() + "." + variant + ".Clock").getMethod("ticks");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Stitch has no clock " + variant, e);
        }
        return () -> {
            try {
                return (long) ticks.invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    /** The reader for a variant, read through on every call. */
    @SuppressWarnings("unchecked")
    public static Supplier<List<Stitch>> of(String variant) {
        Method read;
        try {
            read = Class.forName(Readers.class.getPackageName() + "." + variant + ".Stitches").getMethod("read");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Stitch has no resource pack reader " + variant, e);
        }
        return () -> {
            try {
                return (List<Stitch>) read.invoke(null);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof RuntimeException r) {
                    throw r;
                }
                if (e.getCause() instanceof Error r) {
                    throw r;
                }
                throw new IllegalStateException(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    /**
     * Runs {@code listener} on the render thread during each resource pack reload, late in its apply phase:
     * once the reload listeners registered before the reader's (at its first read) have applied, with the
     * new packs readable.
     */
    public static void onReload(String variant, Runnable listener) {
        try {
            Class.forName(Readers.class.getPackageName() + "." + variant + ".Stitches")
                .getMethod("onReload", Runnable.class)
                .invoke(null, listener);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Stitch has no resource pack reader " + variant, e);
        }
    }
}
