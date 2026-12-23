package net.neoforged.bus.api;

/** A sketch. */
public interface ICancellableEvent {
    void setCanceled(boolean canceled);

    boolean isCanceled();
}
