package io.github.gmwester.ultimateloader.plan;

/** What to do with a file from the mods folder. */
public enum Route {
    /** Hand it to the loader untouched. */
    NATIVE,
    /** Rewrite it for this game and loader first. */
    TRANSLATE,
    /** Leave it out. */
    SKIP
}
