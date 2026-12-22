package io.github.gmwester.ultimateloader.names;

/** The different sets of names one version of the game goes by. */
public enum Namespace {
    /** The scrambled names inside the game file, new in every release. */
    OFFICIAL,
    /** Fabric's ids. The same thing keeps the same id from release to release. */
    INTERMEDIARY,
    /** The names Mojang itself uses. From 26.1 on the game file has them too. */
    MOJANG,
    /** Forge's ids. */
    SRG
}
