package io.github.ashleythew.stitch.iris;

import java.lang.reflect.Method;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;

/**
 * Minecraft's own clock in Iris's programs: a uniform of Stitch's, beside the shader pack clock's
 * (frameTimeCounter). That one counts the seconds the client has been drawing, so it says how much time has
 * passed but not when anything happened: a stitch told the game time an animation starts at (by an item's
 * colour, say) can't place it. Iris's classes are found by name, as everywhere in this module.
 */
public final class IrisClock {

    /** 0 to 1 over 24000 ticks of game time, as Minecraft's GameTime in its core shaders. */
    static final String UNIFORM = "stitch_worldClock";

    private static final double DAY = 24000.0;

    /** The world's game time in ticks; set by the loader's mod. */
    private static volatile LongSupplier ticks;

    private static volatile Names names;
    private static volatile boolean looked;

    private IrisClock() {
    }

    public static void ticks(LongSupplier source) {
        ticks = source;
    }

    /** Whether Iris's programs are given the uniform; without it stitches run on the shader pack's clock. */
    static boolean available() {
        return ticks != null && names() != null;
    }

    /** Iris is listing the uniforms of its clocks: the holder takes this one too. */
    public static void register(Object holder) {
        if (!available()) {
            return;
        }
        Names n = names();
        try {
            n.uniform1f.invoke(holder, n.perFrame, UNIFORM, (DoubleSupplier) () -> time(ticks.getAsLong(), partial(n)));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("can't give Iris Minecraft's clock", e);
        }
    }

    static double time(long ticks, float partial) {
        return (Math.floorMod(ticks, (long) DAY) + partial) / DAY;
    }

    private static float partial(Names n) {
        try {
            return (Float) n.tickDelta.invoke(n.state);
        } catch (ReflectiveOperationException e) {
            return 0.0f;
        }
    }

    /** What is called of Iris's: a holder's uniform1f, and how far into the tick the frame is. */
    private record Names(Method uniform1f, Object perFrame, Object state, Method tickDelta) {
    }

    private static Names names() {
        if (!looked) {
            // Iris 1.7 on, and Iris 1.6
            Names found = find("net.irisshaders.iris");
            names = found != null ? found : find("net.coderbot.iris");
            looked = true;
        }
        return names;
    }

    private static Names find(String iris) {
        try {
            ClassLoader loader = IrisClock.class.getClassLoader();
            Class<?> frequency = Class.forName(iris + ".gl.uniform.UniformUpdateFrequency", false, loader);
            Class<?> holder = Class.forName(iris + ".gl.uniform.UniformHolder", false, loader);
            Class<?> state = Class.forName(iris + ".uniforms.CapturedRenderingState", false, loader);
            return new Names(holder.getMethod("uniform1f", frequency, String.class, DoubleSupplier.class),
                frequency.getField("PER_FRAME").get(null), state.getField("INSTANCE").get(null), state.getMethod("getTickDelta"));
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
