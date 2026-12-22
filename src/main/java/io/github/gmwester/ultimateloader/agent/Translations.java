package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.Main;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.HostClasses;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Universe;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.net.FabricApi;
import io.github.gmwester.ultimateloader.net.Fetcher;
import io.github.gmwester.ultimateloader.net.GameFiles;
import io.github.gmwester.ultimateloader.net.MissingData;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.report.Status;
import io.github.gmwester.ultimateloader.translate.Evidence;
import io.github.gmwester.ultimateloader.translate.ModTranslator;
import io.github.gmwester.ultimateloader.translate.Notes;
import io.github.gmwester.ultimateloader.translate.Origin;
import io.github.gmwester.ultimateloader.translate.Rules;
import io.github.gmwester.ultimateloader.util.Files2;
import io.github.gmwester.ultimateloader.util.Json;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Translates mods for one host and keeps the results, so that a mod is only translated once. */
final class Translations {
    static final class Outcome {
        final Status status;
        /** For the player. */
        final List<String> notes;
        /** The translated file, or null. */
        final Path file;
        final Set<String> open;

        Outcome(Status status, List<String> notes, Path file, Set<String> open) {
            this.status = status;
            this.notes = notes;
            this.file = file;
            this.open = open;
        }
    }

    private final Host host;
    private final Path folder;
    private final Universe universe;
    private final Set<String> present = new LinkedHashSet<>();
    private final List<Path> nativeJars = new ArrayList<>();
    private final StringBuilder surroundings = new StringBuilder();
    private GameIndex game;

    /** @param native_ mods the host loads as they are. Others may call into them. */
    Translations(Host host, Path folder, List<ModFile> native_) throws IOException {
        this.host = host;
        this.folder = folder;
        this.universe = new Universe(new GameFiles(new Fetcher(Fetcher.defaultCache())));
        surroundings.append(host).append(' ').append(build());
        Collections.addAll(present, "minecraft", "java", "fabricloader");
        for (ModFile file : native_) {
            surroundings.append(' ').append(file.sha256());
            include(file);
        }
    }

    /** Changes with every build of this loader, so that a new one starts afresh. */
    private static String build() {
        try {
            File self = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (self.isFile()) return Files2.hash("SHA-1", self.toPath());
        } catch (IOException | java.net.URISyntaxException | RuntimeException e) {
            // The version has to do.
        }
        return Main.version();
    }

    private void include(ModFile file) throws IOException {
        nativeJars.add(file.path());
        for (ModInfo mod : file.identities()) {
            if (!host.runs(mod.loader)) continue;
            present.add(mod.id);
            present.addAll(mod.provides);
            for (String nested : mod.nestedJars) {
                Path unpacked = unpack(file.path(), nested);
                if (unpacked != null) include(ModReader.read(unpacked));
            }
        }
    }

    private Path unpack(Path jar, String entry) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry found = zip.getEntry(entry);
            if (found == null) return null;
            byte[] content;
            try (InputStream in = zip.getInputStream(found)) {
                content = Files2.readAll(in);
            }
            Path file = folder.resolve("unpacked").resolve(Files2.hash("SHA-1", content) + ".jar");
            if (!Files.isRegularFile(file)) {
                Files.createDirectories(file.getParent());
                Files.write(file, content);
            }
            return file;
        }
    }

    /** Ids of every mod that is there without translation. */
    Set<String> present() {
        return present;
    }

    /**
     * Checks a mod that says it runs here against the real game, unless it was plainly made for it.
     * Returns the version it was really made for when it does not fit, or null when it does.
     */
    McVersion realVersion(Decision decision) {
        ModInfo mod = decision.mod();
        if (mod == null || !decision.file().identities().contains(mod) || !mod.loader.isFabricLike() && !mod.loader.isForgeLike()) return null;
        List<McVersion> claimed = mod.game.releases();
        if (!mod.game.isUnknown() && !claimed.isEmpty() && claimed.get(0).equals(host.game)) return null;
        Path known = folder.resolve("fits").resolve(decision.file().sha256().substring(0, 32) + "-" + host.game + "-" + host.loader + "-" + host.side.key());
        try {
            if (Files.isRegularFile(known)) return McVersion.parse(new String(Files.readAllBytes(known), StandardCharsets.UTF_8).trim());
            Namespace names = Universe.namesAtRuntime(host.loader, host.game);
            Set<String> missing = Evidence.missing(decision.file().path(), game(), name -> universe.has(host.game, names, name));
            List<String> mixins = new ArrayList<>();
            for (ModInfo.MixinFile config : mod.mixins) mixins.add(config.file);
            boolean fits = missing.isEmpty() && Evidence.mixinsFit(decision.file().path(), mixins, game());
            McVersion real = fits ? null : lowestThatFits(decision.file(), mod);
            Files.createDirectories(known.getParent());
            Files.write(known, (real == null ? "fits" : real.toString()).getBytes(StandardCharsets.UTF_8));
            return real;
        } catch (IOException | RuntimeException e) {
            return null; // then its word has to do
        }
    }

    /** Tries the likeliest versions and takes the one that has the most of what the mod uses. */
    private McVersion lowestThatFits(ModFile file, ModInfo mod) throws MissingData {
        List<McVersion> claimed = mod.game.releases();
        claimed.remove(host.game);
        List<McVersion> likely = new ArrayList<>();
        for (McVersion hint : Origin.hints(file.fileName(), mod.version)) {
            if (claimed.contains(hint)) likely.add(hint);
        }
        boolean ids = mod.loader.isFabricLike();
        Set<String> used = ids ? Evidence.ids(file.path()) : Collections.<String>emptySet();
        McVersion earliest = Origin.earliest(used);
        if (earliest != null) {
            for (McVersion version : claimed) {
                if (version.compareTo(earliest) >= 0 && !likely.contains(version) && likely.size() < 5) likely.add(version);
            }
        }
        // Authors tend to name the version they worked with first.
        if (likely.isEmpty() && !claimed.isEmpty() && !mod.game.isUnknown()) likely.add(claimed.get(0));
        McVersion best = null;
        int fewest = Integer.MAX_VALUE;
        for (McVersion version : likely) {
            int absent = ids && Universe.isHidden(version) && version.atLeast("1.14") ? universe.absentIds(version, used) : 0;
            if (absent < fewest) {
                best = version;
                fewest = absent;
            }
            if (absent == 0) break;
        }
        return best;
    }

    /** The game a mod was made for, and the Fabric API of that time, which is just as much part of what it relies on. */
    private GameIndex source(ModInfo mod, McVersion version, Namespace names) throws MissingData {
        GameIndex old = universe.game(version, names);
        if (!mod.loader.isFabricLike()) return old;
        try {
            Path api = new FabricApi(new Fetcher(Fetcher.defaultCache())).forGame(version);
            List<Path> jars = new ArrayList<>();
            jars.add(api);
            for (ModInfo identity : ModReader.read(api).identities()) {
                for (String nested : identity.nestedJars) jars.add(unpack(api, nested));
            }
            return new GameIndex(old.asSource(), new JarSet(jars));
        } catch (IOException e) {
            return old;
        }
    }

    /** Rules are written with Mojang's names, which exist from 1.14.4 on. */
    private Rules rules(McVersion version, Namespace from, Namespace to) throws MissingData {
        if (version.before("1.14.4") || host.game.before("1.14.4")) return null;
        Namespace real = Namespace.MOJANG;
        GameIndex old = universe.game(version, real);
        GameIndex now = universe.game(host.game, real);
        return Rules.load(old.asSource().names(), old, universe.between(real, version, from, version), now.asSource().names(), now,
                universe.between(real, host.game, to, host.game));
    }

    private synchronized GameIndex game() throws MissingData {
        if (game == null) game = HostClasses.of(host, universe, nativeJars);
        return game;
    }

    Outcome translate(Decision decision) {
        ModFile file = decision.file();
        String key = Files2.hash("SHA-256", (surroundings + " " + file.sha256()).getBytes(StandardCharsets.UTF_8)).substring(0, 32);
        Path out = folder.resolve(key + ".jar");
        Path facts = folder.resolve(key + ".json");
        try {
            if (Files.isRegularFile(out) && Files.isRegularFile(facts)) return read(out, facts);
        } catch (IOException | RuntimeException e) {
            // Damaged, so do it again.
        }
        try {
            return work(decision, out, facts);
        } catch (MissingData e) {
            return new Outcome(Status.SKIPPED, Collections.singletonList(e.getMessage()), null, Collections.<String>emptySet());
        } catch (IOException | RuntimeException | LinkageError | StackOverflowError | OutOfMemoryError e) {
            e.printStackTrace();
            return new Outcome(Status.SKIPPED, Collections.singletonList("It could not be translated (" + e + ")."), null, Collections.<String>emptySet());
        }
    }

    private Outcome work(Decision decision, Path out, Path facts) throws IOException {
        ModInfo mod = decision.mod();
        Namespace from = Universe.namesAtRuntime(mod.loader, decision.madeFor());
        Namespace to = Universe.namesAtRuntime(host.loader, host.game);
        NameMap names = universe.between(from, decision.madeFor(), to, host.game);
        GameIndex source = source(mod, decision.madeFor(), from);
        Rules rules = rules(decision.madeFor(), from, to);
        Notes notes = new Notes();
        ModTranslator.Result result = new ModTranslator(host, game(), present).translate(decision.file(), mod, names, source, rules, out, notes);
        Status status = notes.hasLosses() ? Status.PARTIAL : Status.TRANSLATED;
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("status", status.name());
        json.put("notes", notes.forPlayer());
        json.put("open", result.open);
        json.put("details", notes.details());
        Files.write(facts, Json.write(json).getBytes(StandardCharsets.UTF_8));
        return new Outcome(status, notes.forPlayer(), out, result.open);
    }

    private static Outcome read(Path out, Path facts) throws IOException {
        Map<String, Object> json = Json.parseObject(new String(Files.readAllBytes(facts), StandardCharsets.UTF_8));
        return new Outcome(Status.valueOf(json.get("status").toString()), strings(json.get("notes")), out, new TreeSet<>(strings(json.get("open"))));
    }

    private static List<String> strings(Object list) {
        List<String> strings = new ArrayList<>();
        for (Object item : (List<?>) list) strings.add(item.toString());
        return strings;
    }
}
