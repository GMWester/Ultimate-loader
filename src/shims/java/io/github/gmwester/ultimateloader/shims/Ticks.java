package io.github.gmwester.ultimateloader.shims;

import net.minecraft.client.DeltaTracker;

/** Until 1.20.6 the game handed out how far it was between two ticks as a number. */
public final class Ticks {
    private Ticks() {}

    public static float part(DeltaTracker tracker) {
        return tracker.getGameTimeDeltaPartialTick(true);
    }
}
