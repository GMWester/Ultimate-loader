package io.github.gmwester.ultimateloader.plan;

import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.version.McVersion;

/** What happens to one file, and why. */
public final class Decision {
    private final ModFile file;
    private final ModInfo mod;
    private final McVersion madeFor;
    private final Route route;
    private final String reason;

    public Decision(ModFile file, ModInfo mod, McVersion madeFor, Route route, String reason) {
        this.file = file;
        this.mod = mod;
        this.madeFor = madeFor;
        this.route = route;
        this.reason = reason;
    }

    public Decision skippedBecause(String why) {
        return new Decision(file, mod, madeFor, Route.SKIP, why);
    }

    public ModFile file() {
        return file;
    }

    /** The part of the file that is used, or null when the file is not a mod. */
    public ModInfo mod() {
        return mod;
    }

    /** The Minecraft version it was made for, as close to the host as the mod allows. Null when unknown. */
    public McVersion madeFor() {
        return madeFor;
    }

    public Route route() {
        return route;
    }

    /** For the player. Empty when there is nothing to explain. */
    public String reason() {
        return reason;
    }
}
