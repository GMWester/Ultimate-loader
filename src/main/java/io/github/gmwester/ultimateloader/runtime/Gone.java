package io.github.gmwester.ultimateloader.runtime;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Goes into every translated mod, under a name of its own. Rewritten code calls it, inside the game,
 * so it may use nothing but Java 8.
 */
public final class Gone {
    private static final Set<String> SEEN = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private Gone() {}

    /** Says once that a mod reached for something this version does not have. */
    public static void missing(String mod, String what) {
        if (SEEN.add(what)) {
            System.out.println("[Ultimate Loader] " + mod + " used " + what + ", which this version does not have. Nothing happens instead.");
        }
    }

    /** The value if it is of the wanted kind, otherwise nothing. */
    public static Object as(Object value, Class<?> kind) {
        return kind.isInstance(value) ? value : null;
    }
}
