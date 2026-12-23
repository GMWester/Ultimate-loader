package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.Instrumentation;

/** Java calls this before the game's own main class. */
public final class Agent {
    private Agent() {}

    public static void premain(String args, Instrumentation instrumentation) {
        Preparation preparation = new Preparation(System.getProperties());
        if (!preparation.run(args)) return;
        instrumentation.addTransformer(new FolderRedirect());
        if (preparation.hasFabric()) instrumentation.addTransformer(new StartHook());
        if (!preparation.open().isEmpty()) instrumentation.addTransformer(new AccessOpener(preparation.open()));
    }
}
