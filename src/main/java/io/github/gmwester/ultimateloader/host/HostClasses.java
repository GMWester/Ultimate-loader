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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/** Collects everything a mod can call once the host's game runs, under the names it has there. */
public final class HostClasses {
    private HostClasses() {}

    /** Forge's or NeoForge's own mod file, which brings more jars inside it. Empty for other loaders. */
    public static List<Path> own(Host host) {
        return host.loader.isForgeLike() ? new Changed(host).libraries : Collections.<Path>emptyList();
    }

    /** Whether the changed game that Forge or NeoForge needs has not been made yet. */
    public static boolean isIncomplete(Host host) {
        return host.loader.isForgeLike() && host.game.atLeast("1.13") && new Changed(host).game.isEmpty();
    }

    /** @param mods jars the host loads without our help, with the jars inside them unpacked */
    public static GameIndex of(Host host, Universe universe, List<Path> mods) throws MissingData {
        List<Path> game = new ArrayList<>();
        List<Path> libraries = new ArrayList<>(mods);
        for (Path jar : host.classPath) {
            if (isGame(jar)) game.add(jar);
            else libraries.add(jar);
        }
        Set<String> fixed = Collections.emptySet();
        Changed changed = new Changed(host);
        if (host.loader.isForgeLike()) {
            // Libraries are loaded before the part of Forge and NeoForge that applies mixins.
            fixed = new JarSet(libraries.subList(mods.size(), libraries.size())).names();
            libraries.addAll(changed.libraries);
            game.addAll(0, changed.game);
        }
        // Without the game on the class path, as on some servers, the client from Mojang has to do.
        if (game.isEmpty()) game.add(universe.client(host.game));
        ClassSource names = new JarSet(game);
        Namespace runtime = Universe.namesAtRuntime(host.loader, host.game);
        // What Forge and NeoForge keep already has the names it runs with.
        if (Universe.isHidden(host.game) && changed.game.isEmpty()) names = new Renamed(names, universe.table(host.game, runtime), runtime);
        GameIndex index = new GameIndex(names, new JarSet(libraries));
        index.fix(fixed);
        return index;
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

    /** Forge and NeoForge change the game when they are installed and keep the result among their libraries. */
    private static final class Changed {
        final List<Path> game = new ArrayList<>();
        final List<Path> libraries = new ArrayList<>();

        Changed(Host host) {
            Path root = host.loader.isForgeLike() ? root(host) : null;
            if (root == null) return;
            String side = host.side.key();
            String version = host.loaderVersion;
            // The classes that were changed come first, since they replace the originals.
            game.addAll(jars(root.resolve("net/neoforged/minecraft-" + side + "-patched/" + version), ".jar"));
            List<Path> own = Arrays.asList(root.resolve("net/neoforged/neoforge/" + version),
                    root.resolve("net/minecraftforge/forge/" + host.game + "-" + version), root.resolve("net/neoforged/forge/" + host.game + "-" + version));
            for (Path folder : own) {
                game.addAll(jars(folder, "-" + side + ".jar"));
                libraries.addAll(jars(folder, "-universal.jar"));
            }
            if (game.isEmpty()) return;
            List<Path> rest = new ArrayList<>();
            for (Path folder : list(root.resolve("net/minecraft/" + side))) {
                String name = folder.getFileName().toString();
                if (!name.equals(host.game.toString()) && !name.startsWith(host.game + "-")) continue;
                List<Path> found = jars(folder, "-srg.jar");
                rest.addAll(found.isEmpty() ? jars(folder, "-unpacked.jar") : found);
            }
            game.addAll(rest);
        }

        /** The folder all libraries are in, going by the ones that are known. */
        private static Path root(Host host) {
            List<Path> known = new ArrayList<>(host.classPath);
            known.add(host.gameDir.resolve("libraries/x"));
            for (Path jar : known) {
                for (Path folder = jar.getParent(); folder != null; folder = folder.getParent()) {
                    if (folder.endsWith("libraries") && (Files.isDirectory(folder.resolve("net/neoforged")) || Files.isDirectory(folder.resolve("net/minecraftforge")))) {
                        return folder;
                    }
                }
            }
            return null;
        }

        private static List<Path> jars(Path folder, String end) {
            List<Path> found = new ArrayList<>();
            for (Path file : list(folder)) {
                if (file.getFileName().toString().endsWith(end)) found.add(file);
            }
            return found;
        }

        private static List<Path> list(Path folder) {
            if (!Files.isDirectory(folder)) return Collections.emptyList();
            try (Stream<Path> files = Files.list(folder)) {
                return files.sorted().collect(Collectors.toList());
            } catch (IOException e) {
                return Collections.emptyList();
            }
        }
    }
}
