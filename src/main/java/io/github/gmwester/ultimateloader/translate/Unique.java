package io.github.gmwester.ultimateloader.translate;

/** Names for members we add. Several mods can end up in one game class, so their additions must not clash. */
final class Unique {
    private Unique() {}

    static String prefix(String modId, String className) {
        return "ultimateloader$" + Integer.toHexString((modId + "/" + className).hashCode()) + "$";
    }
}
