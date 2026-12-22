package io.github.gmwester.ultimateloader.game;

import java.util.Set;

/** Somewhere class files can be read from, by internal name. */
public interface ClassSource {
    /** Returns null when it does not have the class. */
    byte[] find(String name);

    /** Every class it has. */
    Set<String> names();
}
