package io.github.gmwester.ultimateloader.shims;

import java.util.Optional;

/** A step of starting the game. Until 1.20.4 mods put work into its queue. */
public final class LoadingStage {
    private static final LoadingStage ANY = new LoadingStage();

    private LoadingStage() {}

    public static LoadingStage any() {
        return ANY;
    }

    public Optional<WorkQueue> getDeferredWorkQueue() {
        return Optional.of(WorkQueue.ONLY);
    }
}
