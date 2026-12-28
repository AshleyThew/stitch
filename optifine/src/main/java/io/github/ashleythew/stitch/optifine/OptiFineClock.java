package io.github.ashleythew.stitch.optifine;

import org.lwjgl.opengl.GL20;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Minecraft's own clock in OptiFine's programs: a uniform of Stitch's, set as OptiFine sets its own when it starts
 * using a program. The shader pack's clock (frameTimeCounter) counts the seconds the client has been drawing, so a
 * stitch told the game time an animation starts at can't place it by that one. All on the render thread.
 */
public final class OptiFineClock {

    /** 0 to 1 over 24000 ticks of game time, as Minecraft's GameTime in its core shaders. */
    static final String UNIFORM = "stitch_worldClock";

    private static final long DAY = 24000L;
    private static final double TICK_NANOS = 50.0e6;

    /** The world's game time in ticks; set by the loader's mod. */
    private static volatile LongSupplier ticks;

    /** Where each program has the uniform, -1 where it hasn't; forgotten when programs are compiled anew. */
    private static final Map<Integer, Integer> LOCATIONS = new HashMap<>();

    /** The tick last seen, and when it was first seen: how far into it a frame is, without Minecraft's own names. */
    private static long last;
    private static long since;

    private OptiFineClock() {
    }

    public static void ticks(LongSupplier source) {
        ticks = source;
    }

    static boolean available() {
        return ticks != null;
    }

    static void compiling() {
        LOCATIONS.clear();
    }

    /** OptiFine has started using a program (0 for none). */
    public static void use(int program) {
        if (program <= 0 || !available()) {
            return;
        }
        int location = LOCATIONS.computeIfAbsent(program, p -> GL20.glGetUniformLocation(p, UNIFORM));
        if (location >= 0) {
            GL20.glUniform1f(location, time(ticks.getAsLong(), System.nanoTime()));
        }
    }

    static float time(long tick, long now) {
        if (tick != last) {
            last = tick;
            since = now;
        }
        return (float) ((Math.floorMod(tick, DAY) + Math.min((now - since) / TICK_NANOS, 1.0)) / DAY);
    }
}
