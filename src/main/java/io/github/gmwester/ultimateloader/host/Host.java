package io.github.gmwester.ultimateloader.host;

import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/** The game that is about to start. */
public final class Host {
    public final McVersion game;
    public final Loader loader;
    public final String loaderVersion;
    public final Side side;
    public final Path gameDir;
    /** Every jar on the game's class path. */
    public final List<Path> classPath;

    public Host(McVersion game, Loader loader, String loaderVersion, Side side, Path gameDir) {
        this(game, loader, loaderVersion, side, gameDir, Collections.<Path>emptyList());
    }

    public Host(McVersion game, Loader loader, String loaderVersion, Side side, Path gameDir, List<Path> classPath) {
        this.game = game;
        this.loader = loader;
        this.loaderVersion = loaderVersion;
        this.side = side;
        this.gameDir = gameDir;
        this.classPath = classPath;
    }

    /** NeoForge began as Forge under another name, and for 1.20.1 the two still take the same mods. */
    public boolean runs(Loader madeFor) {
        if (madeFor == loader) return true;
        if (loader == Loader.QUILT && madeFor == Loader.FABRIC) return true;
        return loader.isForgeLike() && madeFor.isForgeLike() && game.equals(McVersion.parse("1.20.1"));
    }

    @Override
    public String toString() {
        return loader.title + " " + loaderVersion + ", Minecraft " + game + ", " + side.key();
    }
}
