package io.github.gmwester.ultimateloader.shims;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.neoforged.fml.ModContainer;

/** Mods start side by side, and this does what they want done one after the other. */
public final class WorkQueue {
    static final WorkQueue ONLY = new WorkQueue();

    private WorkQueue() {}

    public synchronized CompletableFuture<Void> enqueueWork(ModContainer mod, Runnable work) {
        work.run();
        return CompletableFuture.completedFuture(null);
    }

    public synchronized <T> CompletableFuture<T> enqueueWork(ModContainer mod, Supplier<T> work) {
        return CompletableFuture.completedFuture(work.get());
    }
}
