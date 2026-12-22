package io.github.gmwester.ultimateloader.host;

import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.game.Renamed;
import io.github.gmwester.ultimateloader.link.Universe;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.net.MissingData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/** Collects everything a mod can call once the host's game runs, under the names it has there. */
public final class HostClasses {
    private HostClasses() {}

    /** @param mods jars the host loads without our help, with the jars inside them unpacked */
    public static GameIndex of(Host host, Universe universe, List<Path> mods) throws MissingData {
        List<Path> game = new ArrayList<>();
        List<Path> libraries = new ArrayList<>(mods);
        for (Path jar : host.classPath) {
            if (isGame(jar)) game.add(jar);
            else libraries.add(jar);
        }
        // Without the game on the class path, as on some servers, the client from Mojang has to do.
        if (game.isEmpty()) game.add(universe.client(host.game));
        ClassSource names = new JarSet(game);
        Namespace runtime = Universe.namesAtRuntime(host.loader, host.game);
        if (Universe.isHidden(host.game)) names = new Renamed(names, universe.table(host.game, runtime), runtime);
        return new GameIndex(names, new JarSet(libraries));
    }

    /** These two classes have gone by their own names in every version. */
    private static boolean isGame(Path jar) {
        if (!Files.isRegularFile(jar)) return false;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            return zip.getEntry("net/minecraft/server/MinecraftServer.class") != null || zip.getEntry("net/minecraft/client/main/Main.class") != null;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }
}
