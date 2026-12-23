package net.neoforged.bus.api;

import java.util.function.Consumer;

/** A sketch. */
public interface IEventBus {
    <T extends Event> T post(T event);

    void register(Object target);

    void unregister(Object target);

    <T extends Event> void addListener(EventPriority priority, boolean receiveCanceled, Class<T> type, Consumer<T> listener);
}
