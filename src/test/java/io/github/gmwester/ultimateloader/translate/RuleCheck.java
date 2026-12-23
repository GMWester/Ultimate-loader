package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.game.Libraries;
import io.github.gmwester.ultimateloader.link.Universe;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.net.FabricApi;
import io.github.gmwester.ultimateloader.net.Fetcher;
import io.github.gmwester.ultimateloader.net.GameFiles;
import io.github.gmwester.ultimateloader.net.LoaderApi;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * For writing rules: says which of them do not take hold between two versions although what they are about is gone.
 * Not a test, since it needs the real games. Arguments: a folder for downloads, loader:version twice, and
 * the files of the game's libraries.
 */
public final class RuleCheck {
    private static final class Game {
        final GameIndex index;
        final McVersion version;

        Game(Universe universe, Fetcher fetcher, String text, List<Path> libraries) throws Exception {
            version = McVersion.parse(text.substring(text.indexOf(':') + 1));
            Loader loader = Loader.valueOf(text.substring(0, text.indexOf(':')).toUpperCase(java.util.Locale.ROOT));
            List<Path> jars = new ArrayList<>(libraries);
            if (loader.isFabricLike()) {
                Path api = new FabricApi(fetcher).forGame(version);
                jars.add(api);
                jars.add(new FabricApi(fetcher).loader());
                for (ModInfo mod : ModReader.read(api).identities()) {
                    for (String nested : mod.nestedJars) jars.add(unpack(api, nested));
                }
            } else {
                jars.addAll(new LoaderApi(fetcher).jars(loader, version));
            }
            // As they are shipped: with the names the game runs with.
            Namespace names = Universe.namesAtRuntime(loader, version);
            io.github.gmwester.ultimateloader.link.NameMap back = universe.between(names, version, Namespace.MOJANG, version);
            index = new GameIndex(universe.game(version, Namespace.MOJANG).asSource(), new Libraries(new JarSet(jars), name -> {
                String there = back.cls(name);
                return there == null ? name : there;
            }));
        }

        private static Path unpack(Path jar, String entry) throws Exception {
            Path out = Files.createTempFile("nested", ".jar");
            out.toFile().deleteOnExit();
            try (ZipFile zip = new ZipFile(jar.toFile()); InputStream in = zip.getInputStream(zip.getEntry(entry))) {
                Files.copy(in, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return out;
        }
    }

    private static String lacked;

    public static void main(String[] args) throws Exception {
        Fetcher fetcher = new Fetcher(Paths.get(args[0]));
        Universe universe = new Universe(new GameFiles(fetcher));
        List<Path> libraries = new ArrayList<>();
        for (int i = 3; i < args.length; i++) libraries.add(Paths.get(args[i]));
        Game old = new Game(universe, fetcher, args[1], new ArrayList<Path>()); // nobody fetches libraries for the old game
        Game now = new Game(universe, fetcher, args[2], libraries);
        String[] lines = Rules.shipped().split("\\R");
        int active = 0;
        int needed = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replaceAll("#.*", "").trim();
            if (line.isEmpty()) continue;
            int count = count(universe, line, old, now);
            if (count > 0) active++;
            if (line.startsWith("guard ") || line.startsWith("default ") || line.startsWith("convert ") || line.startsWith("raw ") || line.startsWith("implement ")) continue;
            String left = line.replaceAll("^override ", "").split("<->|->|<-")[0].trim();
            boolean cls = left.startsWith("class ");
            boolean was = count(universe, left + (cls ? " -> net/minecraft/world/level/Level" : " -> nothing"), old, now) > 0;
            boolean is = !cls && count(universe, left + " -> nothing", now, now) > 0;
            if (!was || is) continue;
            needed++;
            if (count == 0) System.out.println("does not take hold: line " + (i + 1) + ": " + line + (lacked == null ? "" : "\n    lacks " + lacked));
        }
        System.out.println(active + " of the rules take part, " + needed + " are about something that is gone");
    }

    private static int count(Universe universe, String text, Game old, Game now) throws Exception {
        Namespace real = Namespace.MOJANG;
        Rules rules = Rules.parse(text, Shims.shipped(), old.index.asSource().names(), old.index, universe.between(real, old.version, real, old.version),
                now.index.asSource().names(), now.index, universe.between(real, now.version, real, now.version));
        if (text.contains("shims/")) lacked = rules.shims().lacked;
        else if (!text.endsWith("nothing") && !text.endsWith("/Level")) lacked = null;
        return rules.count();
    }
}
