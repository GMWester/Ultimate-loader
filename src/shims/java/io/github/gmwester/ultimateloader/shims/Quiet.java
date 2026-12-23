package io.github.gmwester.ultimateloader.shims;

import net.fabricmc.fabric.api.event.Event;

/** Stands in for an event that this version does not have. Mods can listen to it, and nothing ever happens. */
public final class Quiet extends Event<Object> {
    private static final Event<Object> ONLY = new Quiet();

    public static Event<Object> event() {
        return ONLY;
    }

    @Override
    public void register(Object listener) { }
}
