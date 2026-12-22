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

    /**
     * Called when a mod's code failed where the game was calling into it. Mistakes that come from the
     * translation end here, so that the game goes on. Anything the game may be waiting for passes through.
     */
    public static void failed(Throwable error, String mod, String where) {
        boolean mistake = error instanceof LinkageError || error instanceof RuntimeException && error.getClass().getName().startsWith("java.");
        if (!mistake) Gone.<RuntimeException>passOn(error);
        if (SEEN.add(where + " " + error.getClass().getName())) {
            System.out.println("[Ultimate Loader] " + mod + " failed in " + where + ". The game goes on without it.");
            error.printStackTrace(System.out);
        }
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void passOn(Throwable error) throws E {
        throw (E) error;
    }

    /** The value if it is of the wanted kind, otherwise nothing. */
    public static Object as(Object value, Class<?> kind) {
        return kind.isInstance(value) ? value : null;
    }
}
