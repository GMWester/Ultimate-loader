package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.Main;
import io.github.gmwester.ultimateloader.fabric.Bundle;
import io.github.gmwester.ultimateloader.game.Added;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.game.Libraries;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.HostClasses;
import io.github.gmwester.ultimateloader.link.AcrossLoaders;
import io.github.gmwester.ultimateloader.link.Chain;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Universe;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.names.MemberNames;
import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.net.FabricApi;
import io.github.gmwester.ultimateloader.net.Fetcher;
import io.github.gmwester.ultimateloader.net.ForgeFabricApi;
import io.github.gmwester.ultimateloader.net.GameFiles;
import io.github.gmwester.ultimateloader.net.LoaderApi;
import io.github.gmwester.ultimateloader.net.MissingData;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.plan.Route;
import io.github.gmwester.ultimateloader.report.Status;
import io.github.gmwester.ultimateloader.translate.Evidence;
import io.github.gmwester.ultimateloader.translate.ModTranslator;
import io.github.gmwester.ultimateloader.translate.Notes;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
        /** Parts of the game it needs opened. */
        final Set<String> open;
        /** Ids of the mods inside it. */
        final Set<String> inside;

        Outcome(Status status, List<String> notes, Path file, Set<String> open, Set<String> inside) {
            this.status = status;
            this.notes = notes;
            this.file = file;
            this.open = open;
            this.inside = inside;
        }

        static Outcome skipped(String why) {
            return new Outcome(Status.SKIPPED, Collections.singletonList(why), null, Collections.<String>emptySet(), Collections.<String>emptySet());
        }
    }

    private final Host host;
    private final Path folder;
    private final Universe universe;
    private final Set<String> present = new LinkedHashSet<>();
    private final List<Path> nativeJars = new ArrayList<>();
    /** What Fabric mods find on Fabric, for hosts that are not Fabric: its loader's file and Fabric API. */
    private final List<Path> fabricJars = new ArrayList<>();
    private final Fetcher fetcher = new Fetcher(Fetcher.defaultCache());
    private Path fabricLoader;
    private final Map<String, JarSet> apis = new HashMap<>();
    /** What those add to the game's classes. */
    private final Map<JarSet, Added> addedByApis = new HashMap<>();
    /** All mods the player has, by every id they go by. */
    private final Map<String, ModFile> others = new HashMap<>();
    private final StringBuilder surroundings = new StringBuilder();
    private GameIndex game;

    /** @param native_ mods the host loads as they are. Others may call into them. */
    Translations(Host host, Path folder, List<ModFile> native_) throws IOException {
        this.host = host;
        this.folder = folder;
        this.universe = new Universe(new GameFiles(fetcher));
        surroundings.append(host).append(' ').append(System.getProperty("java.class.version")).append(' ').append(build());
        Collections.addAll(present, "minecraft", "java", "fabricloader");
        Set<Path> own = new LinkedHashSet<>(HostClasses.own(host));
        for (Path library : host.loader.isForgeLike() ? host.classPath : Collections.<Path>emptyList()) {
            if (!ModReader.nested(library).isEmpty()) own.add(library);
        }
        for (Path file : own) include(ModReader.read(file), nativeJars, true);
        for (ModFile file : native_) {
            surroundings.append(' ').append(file.sha256());
            include(file, nativeJars);
        }
    }

    /**
     * Gets ready what Fabric mods rely on, for a host that is not Fabric. Returns Fabric API, translated, or null when it is not needed.
     */
    Outcome bringFabric(boolean api) throws IOException {
        String version = FabricApi.LOADER;
        fabricLoader = new FabricApi(fetcher).loader();
        include(ModReader.read(fabricLoader), fabricJars); // with what is inside it, which mods rely on as well
        surroundings.append(" fabric ").append(version);
        if (!api) return null;
        try {
            Path made = new ForgeFabricApi(fetcher).forHost(host.game, host.loader);
            if (made != null) {
                ModFile file = ModReader.read(made);
                surroundings.append(' ').append(file.sha256());
                include(file, nativeJars);
                // Fabric mods know its parts under names that Forge does not allow.
                for (String id : new ArrayList<>(present)) present.add(id.replace('_', '-'));
                return new Outcome(Status.NATIVE, Collections.<String>emptyList(), made, Collections.<String>emptySet(), Collections.<String>emptySet());
            }
        } catch (MissingData e) {
            // Then the original has to do.
        }
        ModFile file = ModReader.read(new FabricApi(fetcher).forGame(host.game));
        surroundings.append(' ').append(file.sha256());
        Outcome outcome = translate(new Decision(file, file.identities().get(0), host.game, Route.TRANSLATE, ""));
        if (outcome.file != null) {
            include(ModReader.read(outcome.file), fabricJars);
            synchronized (this) {
                game = null;
            }
        }
        return outcome;
    }

    /** Packs translated Fabric mods into one file for Forge or NeoForge. */
    Path bundle(List<Path> mods) throws IOException {
        StringBuilder key = new StringBuilder(surroundings);
        for (Path mod : mods) key.append(' ').append(mod.getFileName());
        Path out = folder.resolve("fabric-" + Files2.hash("SHA-256", key.toString().getBytes(StandardCharsets.UTF_8)).substring(0, 32) + ".jar");
        if (Files.isRegularFile(out)) return out;
        Bundle bundle = new Bundle(host, HostClasses.of(host, universe, nativeJars).asSource().names());
        for (Path mod : mods) bundle.add(mod);
        String names = null;
        if (Universe.isHidden(host.game)) names = names(universe.table(host.game, Namespace.INTERMEDIARY, Universe.namesAtRuntime(host.loader, host.game)));
        bundle.write(out, fabricLoader, names, packVersion());
        return out;
    }

    /** What Fabric's ids are called on this host. */
    private String names(NameTable table) {
        Namespace here = Universe.namesAtRuntime(host.loader, host.game);
        StringBuilder text = new StringBuilder();
        for (NameTable.ClassNames c : table.classes()) {
            text.append(c.name(Namespace.INTERMEDIARY)).append('\t').append(c.name(here)).append('\n');
            List<MemberNames> members = new ArrayList<>(c.methods());
            members.addAll(c.fields());
            for (MemberNames m : members) {
                String id = m.name(Namespace.INTERMEDIARY);
                if (id.startsWith("method_") || id.startsWith("field_")) text.append(id).append('\t').append(m.name(here)).append('\n');
            }
        }
        return text.toString();
    }

    private Object packVersion() {
        try (ZipFile zip = new ZipFile(universe.client(host.game).toFile())) {
            try (InputStream in = zip.getInputStream(zip.getEntry("version.json"))) {
                return Json.parseObject(new String(Files2.readAll(in), StandardCharsets.UTF_8)).get("pack_version");
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Changes with every build of this loader, so that a new one starts afresh. */
    static String build() {
        try {
            File self = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (self.isFile()) return Files2.hash("SHA-1", self.toPath());
        } catch (IOException | java.net.URISyntaxException | RuntimeException e) {
            // The version has to do.
        }
        return Main.version();
    }

    private void include(ModFile file, List<Path> jars) throws IOException {
        include(file, jars, false);
    }

    /** @param own whether it belongs to the host itself, whatever its description looks like */
    private void include(ModFile file, List<Path> jars, boolean own) throws IOException {
        jars.add(file.path());
        Set<String> inside = new LinkedHashSet<>(own ? ModReader.nested(file.path()) : Collections.<String>emptyList());
        for (ModInfo mod : file.identities()) {
            if (jars == nativeJars && !own && !host.runs(mod.loader)) continue;
            present.add(mod.id);
            present.addAll(mod.provides);
            inside.addAll(mod.nestedJars);
        }
        for (String nested : inside) {
            Path unpacked = unpack(file.path(), nested);
            if (unpacked != null) include(ModReader.read(unpacked), jars, own);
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

    /** Tells which mods there are, because one may use what another adds to the game. */
    void among(Collection<ModFile> all) {
        for (ModFile file : all) {
            for (ModInfo mod : file.identities()) {
                others.putIfAbsent(mod.id, file);
                for (String id : mod.provides) others.putIfAbsent(id, file);
            }
        }
    }

    /** The mods this one builds on, and those they build on. */
    private Collection<ModFile> foundations(ModFile file) {
        Map<String, ModFile> found = new TreeMap<>();
        Deque<ModFile> next = new ArrayDeque<>(Collections.singletonList(file));
        while (!next.isEmpty()) {
            for (ModInfo mod : next.poll().identities()) {
                for (ModInfo.Dependency needed : mod.depends) {
                    ModFile there = others.get(needed.id);
                    if (there != null && there != file && found.put(there.sha256(), there) == null) next.add(there);
                }
            }
        }
        return found.values();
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
        if (decision.route() == Route.TRANSLATE) return betterVersion(decision);
        List<McVersion> claimed = mod.game.releases();
        if (!mod.game.isUnknown() && !claimed.isEmpty() && claimed.get(0).equals(host.game)) return null;
        Path known = folder.resolve("fits").resolve(decision.file().sha256().substring(0, 32) + "-" + host.game + "-" + host.loader + "-" + host.side.key());
        try {
            if (Files.isRegularFile(known)) return McVersion.parse(new String(Files.readAllBytes(known), StandardCharsets.UTF_8).trim());
            Namespace names = Universe.namesAtRuntime(host.loader, host.game);
            Set<String> missing = Evidence.missing(decision.file().path(), game(), name -> universe.has(host.game, names, name),
                    Evidence.opened(decision.file().path(), mod));
            List<String> mixins = new ArrayList<>();
            for (ModInfo.MixinFile config : mod.mixins) mixins.add(config.file);
            boolean fits = missing.isEmpty() && Evidence.mixinsFit(decision.file().path(), mixins, game());
            McVersion real = fits ? null : new MadeFor(universe).find(decision.file(), mod, null, host.game);
            Files.createDirectories(known.getParent());
            Files.write(known, (real == null ? "fits" : real.toString()).getBytes(StandardCharsets.UTF_8));
            return real;
        } catch (IOException | RuntimeException e) {
            return null; // then its word has to do
        }
    }

    /** Another version than the planned one when the mod was plainly built with that, or null. */
    private McVersion betterVersion(Decision decision) {
        Path known = folder.resolve("fits").resolve(decision.file().sha256().substring(0, 32) + "-" + decision.madeFor() + "-" + decision.mod().loader);
        try {
            McVersion real;
            if (Files.isRegularFile(known)) {
                real = McVersion.parse(new String(Files.readAllBytes(known), StandardCharsets.UTF_8).trim());
            } else {
                real = new MadeFor(universe).find(decision.file(), decision.mod(), decision.madeFor(), null);
                Files.createDirectories(known.getParent());
                Files.write(known, String.valueOf(real).getBytes(StandardCharsets.UTF_8));
            }
            return real == null || real.equals(decision.madeFor()) ? null : real;
        } catch (IOException | RuntimeException e) {
            return null; // then the plan has to do
        }
    }

    /** The game a mod was made for, and the API of its loader at that time, which is just as much part of what it relies on. */
    private GameIndex source(ModInfo mod, McVersion version, Namespace names) throws MissingData {
        GameIndex old = universe.game(version, names);
        // Fabric API itself is made of parts that call each other, and they all come along.
        if (mod.id.equals("fabric-api") || mod.id.equals("fabric")) return old;
        JarSet api = api(mod.loader, version);
        return api == null ? old : new GameIndex(old.asSource(), api).with(addedByApis.get(api));
    }

    /** Null when it cannot be had. */
    private JarSet api(Loader loader, McVersion version) {
        String key = (loader.isFabricLike() ? "fabric" : loader) + " " + version;
        synchronized (apis) {
            if (apis.containsKey(key)) return apis.get(key);
            JarSet api = null;
            try {
                List<Path> jars = new ArrayList<>();
                if (loader.isFabricLike()) {
                    Path file = new FabricApi(fetcher).forGame(version);
                    jars.add(file);
                    for (ModInfo identity : ModReader.read(file).identities()) {
                        for (String nested : identity.nestedJars) jars.add(unpack(file, nested));
                    }
                } else if (loader.isForgeLike()) {
                    jars.addAll(new LoaderApi(fetcher).jars(loader, version));
                }
                if (!jars.isEmpty()) {
                    api = new JarSet(jars);
                    addedByApis.put(api, Added.by(jars, false));
                }
            } catch (IOException e) {
                // Less is known about what the mod uses then.
            }
            apis.put(key, api);
            return api;
        }
    }

    /** Rules are written with Mojang's names, which exist from 1.14.4 on. */
    private Rules rules(McVersion version, Namespace from, Namespace to, GameIndex source) throws MissingData {
        if (version.before("1.14.4") || host.game.before("1.14.4")) return null;
        Namespace real = Namespace.MOJANG;
        GameIndex old = new GameIndex(universe.game(version, real).asSource(), libraries(source, version, from));
        GameIndex now = new GameIndex(universe.game(host.game, real).asSource(), libraries(game(), host.game, to));
        return Rules.load(old.asSource().names(), old, universe.between(real, version, from, version), now.asSource().names(), now,
                universe.between(real, host.game, to, host.game));
    }

    /** Libraries such as Fabric API mention the game's classes, and the rules only know Mojang's names for those. */
    private Libraries libraries(GameIndex all, McVersion version, Namespace names) throws MissingData {
        if (names == Namespace.MOJANG) return new Libraries(all.asSource());
        io.github.gmwester.ultimateloader.link.NameMap back = universe.between(names, version, Namespace.MOJANG, version);
        return new Libraries(all.asSource(), name -> {
            String there = back.cls(name);
            return there == null ? name : there;
        });
    }

    private synchronized GameIndex game() throws MissingData {
        if (game == null) {
            List<Path> jars = new ArrayList<>(nativeJars);
            jars.addAll(fabricJars);
            game = HostClasses.of(host, universe, jars).with(Added.by(jars, false));
        }
        return game;
    }

    Outcome translate(Decision decision) {
        ModFile file = decision.file();
        Collection<ModFile> foundations = foundations(file);
        StringBuilder all = new StringBuilder(surroundings).append(' ').append(file.sha256());
        for (ModFile needed : foundations) all.append(' ').append(needed.sha256());
        String key = Files2.hash("SHA-256", all.toString().getBytes(StandardCharsets.UTF_8)).substring(0, 32);
        Path out = folder.resolve(key + ".jar");
        Path facts = folder.resolve(key + ".json");
        try {
            if (Files.isRegularFile(out) && Files.isRegularFile(facts)) return read(out, facts);
        } catch (IOException | RuntimeException e) {
            // Damaged, so do it again.
        }
        try {
            return work(decision, foundations, out, facts);
        } catch (MissingData e) {
            return Outcome.skipped(e.getMessage());
        } catch (ModTranslator.Unsuitable e) {
            return Outcome.skipped(e.getMessage());
        } catch (IOException | RuntimeException | LinkageError | StackOverflowError | OutOfMemoryError e) {
            e.printStackTrace();
            return Outcome.skipped("It could not be translated (" + e + ").");
        }
    }

    private Outcome work(Decision decision, Collection<ModFile> foundations, Path out, Path facts) throws IOException {
        ModInfo mod = decision.mod();
        Namespace from = Universe.namesAtRuntime(mod.loader, decision.madeFor());
        Namespace to = Universe.namesAtRuntime(host.loader, host.game);
        NameMap names = universe.between(from, decision.madeFor(), to, host.game);
        GameIndex source = source(mod, decision.madeFor(), from);
        JarSet api = mod.loader.isForgeLike() ? api(mod.loader, decision.madeFor()) : null;
        if (api != null) names = new Chain(names, new AcrossLoaders(api.names(), game()));
        Rules rules = rules(decision.madeFor(), from, to, source);
        Notes notes = new Notes();
        List<Path> adding = new ArrayList<>(Collections.singletonList(decision.file().path()));
        for (ModFile needed : foundations) adding.add(needed.path());
        ModTranslator.Result result = new ModTranslator(host, game(), present).adding(Added.by(adding, true)).from(decision.madeFor()).translate(decision.file(), mod, names, source, rules, out, notes);
        Status status = notes.hasLosses() ? Status.PARTIAL : Status.TRANSLATED;
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("status", status.name());
        json.put("notes", notes.forPlayer());
        json.put("share", notes.share());
        json.put("open", result.open);
        json.put("inside", result.inside);
        json.put("details", notes.details());
        Files.write(facts, Json.write(json).getBytes(StandardCharsets.UTF_8));
        return new Outcome(status, notes.forPlayer(), out, result.open, result.inside);
    }

    private static Outcome read(Path out, Path facts) throws IOException {
        Map<String, Object> json = Json.parseObject(new String(Files.readAllBytes(facts), StandardCharsets.UTF_8));
        return new Outcome(Status.valueOf(json.get("status").toString()), strings(json.get("notes")), out, new TreeSet<>(strings(json.get("open"))),
                new TreeSet<>(strings(json.get("inside"))));
    }

    private static List<String> strings(Object list) {
        List<String> strings = new ArrayList<>();
        for (Object item : (List<?>) list) strings.add(item.toString());
        return strings;
    }
}
