package net.neoforged.bus.api;

/** A sketch. */
public interface IEventBus {
    <T extends Event> T post(T event);
}
