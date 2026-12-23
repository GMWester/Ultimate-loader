package io.github.gmwester.ultimateloader.shims;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;

/** Events that can be called off. In Forge that was up to every event, in NeoForge only some have it. */
public final class Events {
    /** Events of mods themselves, which NeoForge knows nothing about. */
    private static final Map<Event, Boolean> CANCELED = Collections.synchronizedMap(new WeakHashMap<>());

    private Events() {}

    /** Returns whether someone called it off, as it used to. */
    public static boolean post(IEventBus bus, Event event) {
        return isCanceled(bus.post(event));
    }

    public static void cancel(Event event, boolean canceled) {
        if (event instanceof ICancellableEvent) ((ICancellableEvent) event).setCanceled(canceled);
        else if (canceled) CANCELED.put(event, true);
        else CANCELED.remove(event);
    }

    public static boolean isCanceled(Event event) {
        return event instanceof ICancellableEvent ? ((ICancellableEvent) event).isCanceled() : CANCELED.containsKey(event);
    }

    public static boolean isCancelable(Event event) {
        return event instanceof ICancellableEvent;
    }
}
