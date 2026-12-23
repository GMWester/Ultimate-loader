package net.neoforged.fml;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** A sketch. */
public class DeferredWorkQueue {
    public DeferredWorkQueue(String name) {}

    public native CompletableFuture<Void> enqueueWork(ModContainer mod, Runnable work);

    public native <T> CompletableFuture<T> enqueueWork(ModContainer mod, Supplier<T> work);
}
