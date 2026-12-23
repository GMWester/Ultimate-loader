package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.Instrumentation;

/** Java calls this before anything of the game runs, because the file is given as {@code -javaagent}. */
public final class Agent {
    /** What is left to do once the loader's own files are complete, or null. */
    static Runnable pending;

    private Agent() {}

    public static void premain(String args, Instrumentation instrumentation) {
        Preparation preparation = new Preparation(System.getProperties());
        if (preparation.isTooEarly(args)) {
            pending = () -> prepare(preparation, args, instrumentation);
            instrumentation.addTransformer(new LateStart());
        } else {
            prepare(preparation, args, instrumentation);
        }
    }

    /** Called from the first line of Forge or NeoForge when their files had to be made first. */
    public static synchronized void late() {
        Runnable now = pending;
        pending = null;
        if (now != null) now.run();
    }

    private static void prepare(Preparation preparation, String args, Instrumentation instrumentation) {
        if (!preparation.run(args)) return;
        instrumentation.addTransformer(new FolderRedirect());
        if (preparation.start() != null) {
            instrumentation.addTransformer(new Watch());
            instrumentation.addTransformer(new OlderCommands());
            Watch.begin(preparation.start());
        }
        if (preparation.hasFabric()) instrumentation.addTransformer(new StartHook());
        if (!preparation.open().isEmpty()) instrumentation.addTransformer(new AccessOpener(preparation.open()));
    }
}
