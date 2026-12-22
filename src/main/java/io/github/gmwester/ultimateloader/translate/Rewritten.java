package io.github.gmwester.ultimateloader.translate;

import java.util.Map;
import java.util.Set;

/** A mod's classes after translation. */
public final class Rewritten {
    /** Internal name to class file, stand-ins included. */
    public final Map<String, byte[]> classes;
    /** Parts of the game that have to be opened up: {@code owner}, {@code owner.field} or {@code owner.method(desc)}. */
    public final Set<String> open;

    Rewritten(Map<String, byte[]> classes, Set<String> open) {
        this.classes = classes;
        this.open = open;
    }
}
