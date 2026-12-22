package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.Instrumentation;

/** Java calls this before the game's own main class. */
public final class Agent {
    private Agent() {}

    public static void premain(String args, Instrumentation instrumentation) {
        if (new Preparation(System.getProperties()).run(args)) {
            instrumentation.addTransformer(new FolderRedirect());
        }
    }
}
