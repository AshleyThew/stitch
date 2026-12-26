package io.github.ashleythew.stitch.minecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.LevelAccessor;

/**
 * The world's game time, as the server counts it. Read from the level's data, whose names are the same from
 * 1.18.2 to today; the level's own getGameTime moved to another class (and intermediary name) by 1.21.11.
 */
public final class Clock {

    private Clock() {
    }

    /** The game time in ticks; 0 outside a world. */
    public static long ticks() {
        LevelAccessor level = Minecraft.getInstance().level;
        return level == null ? 0L : level.getLevelData().getGameTime();
    }
}
