package io.github.gmwester.ultimateloader.runtime;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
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

    /** What the game handed over in calls that are still going on, and the mod knows nothing about. */
    private static final ThreadLocal<ArrayList<Object[]>> AROUND = new ThreadLocal<>();

    public static void enter(Object[] values) {
        ArrayList<Object[]> around = AROUND.get();
        if (around == null) AROUND.set(around = new ArrayList<>());
        around.add(values);
    }

    public static void leave() {
        ArrayList<Object[]> around = AROUND.get();
        around.remove(around.size() - 1);
    }

    /** For an argument the game wants and the mod did not give: the latest thing of that kind from the game itself, or nothing. */
    public static Object around(Class<?> kind) {
        ArrayList<Object[]> around = AROUND.get();
        for (int i = around == null ? -1 : around.size() - 1; i >= 0; i--) {
            for (Object value : around.get(i)) {
                if (kind.isInstance(value)) return value;
            }
        }
        return null;
    }

    /**
     * The arguments of a call the game makes, with those the mod changed in their places.
     *
     * @param places for each of the mod's arguments, its place among the new ones, or a zero when it has none
     */
    public static Object[] placed(Object[] now, Object[] mods, String places) {
        Object[] all = now.clone();
        for (int i = 0; i < mods.length && i < places.length(); i++) {
            int place = places.charAt(i) - '0' - 1;
            if (place >= 0) all[place] = mods[i];
        }
        return all;
    }

    public static Object or(Object first, Object second) {
        return first != null ? first : second;
    }

    /** The value if it is of the wanted kind or can be made into it, otherwise nothing. */
    public static Object as(Object value, Class<?> kind) {
        if (kind.isInstance(value)) return value;
        if (kind == Optional.class) return Optional.ofNullable(value);
        if (value instanceof Optional) return as(((Optional<?>) value).orElse(null), kind);
        if (kind.isArray() && value instanceof Collection && !kind.getComponentType().isPrimitive()) {
            Object[] array = (Object[]) Array.newInstance(kind.getComponentType(), 0);
            try {
                return ((Collection<?>) value).toArray(array);
            } catch (ArrayStoreException e) {
                return null; // other things than expected
            }
        }
        if (value instanceof Object[] && kind.isAssignableFrom(ArrayList.class)) return new ArrayList<>(Arrays.asList((Object[]) value));
        if (value instanceof Collection && kind == Set.class) return new LinkedHashSet<>((Collection<?>) value);
        if (value instanceof Collection && kind == List.class) return new ArrayList<>((Collection<?>) value);
        return null;
    }
}
