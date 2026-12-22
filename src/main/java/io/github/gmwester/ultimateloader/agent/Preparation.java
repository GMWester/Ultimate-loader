package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.Main;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.HostDetector;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.net.FabricApi;
import io.github.gmwester.ultimateloader.net.Fetcher;
import io.github.gmwester.ultimateloader.net.MissingData;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.plan.Planner;
import io.github.gmwester.ultimateloader.plan.Route;
import io.github.gmwester.ultimateloader.report.Report;
import io.github.gmwester.ultimateloader.report.Status;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Everything that happens between the player pressing play and the game starting. */
public final class Preparation {
    private static final String[] SETTINGS = {"fabric.modsFolder", "loader.modsDir", FolderRedirect.MODS, FolderRedirect.ROOT};

    private final Properties system;
    private final Set<String> open = new TreeSet<>();

    Preparation(Properties system) {
        this.system = system;
    }

    /** Returns whether the loader should be pointed at the private folder. Never throws. */
    boolean run(String agentArgs) {
        try {
            Host host = HostDetector.detect(agentArgs, system);
            if (host == null) {
                say("There is no mod loader in this instance, so there is nothing to do.");
                return false;
            }
            say("Preparing mods for " + host);
            prepare(host);
            return true;
        } catch (Throwable e) {
            for (String setting : SETTINGS) system.remove(setting);
            say("Something went wrong, so the game starts with the mods folder as it is: " + e);
            e.printStackTrace();
            return false;
        }
    }

    private void prepare(Host host) throws IOException {
        ModsFolder source = new ModsFolder(host);
        Path root = host.gameDir.toAbsolutePath().resolve(".ultimate-loader");
        Path folder = ModsFolder.empty(root);
        Report report = new Report(Main.version(), host);
        List<Decision> decisions = Planner.plan(host, read(source));
        List<ModFile> asIs = new ArrayList<>();
        for (Decision decision : decisions) {
            if (decision.route() == Route.NATIVE) asIs.add(decision.file());
        }
        Path helper = fabricApi(host, decisions, report);
        if (helper != null) {
            asIs.add(ModReader.read(helper));
            ModsFolder.place(helper, folder.resolve(helper.getFileName().toString()));
        }
        Translations translations = new Translations(host, Files.createDirectories(root.resolve("cache")), asIs);
        List<Decision> foreign = new ArrayList<>();
        for (int i = 0; i < decisions.size(); i++) {
            Decision decision = decisions.get(i);
            McVersion real = decision.route() == Route.NATIVE ? translations.realVersion(decision) : null;
            if (real != null) decisions.set(i, decision = new Decision(decision.file(), decision.mod(), real, Route.TRANSLATE, ""));
            if (decision.route() == Route.TRANSLATE) foreign.add(decision);
        }
        Map<Decision, Translations.Outcome> outcomes = foreign.isEmpty() ? Collections.<Decision, Translations.Outcome>emptyMap() : translate(translations, foreign);
        for (Decision decision : decisions) {
            Path target = source.placeFor(decision.file().path(), folder);
            Translations.Outcome outcome = outcomes.get(decision);
            if (decision.route() == Route.NATIVE) {
                ModsFolder.place(decision.file().path(), target);
                report.add(entry(decision, Status.NATIVE, Collections.<String>emptyList()));
            } else if (outcome != null) {
                if (outcome.file != null) ModsFolder.place(outcome.file, target);
                open.addAll(outcome.open);
                report.add(entry(decision, outcome.status, outcome.notes));
            } else {
                report.add(entry(decision, Status.SKIPPED, Collections.singletonList(decision.reason())));
            }
        }
        write(host, report);
        system.setProperty("fabric.modsFolder", folder.toString());
        system.setProperty("loader.modsDir", folder.toString());
        system.setProperty(FolderRedirect.MODS, folder.toString());
        system.setProperty(FolderRedirect.ROOT, folder.getParent().toString());
    }

    /** Parts of the game that translated mods need opened. */
    Set<String> open() {
        return open;
    }

    /** Most Fabric mods need Fabric API. When only its version for another game is there, the right one is fetched. */
    private static Path fabricApi(Host host, List<Decision> decisions, Report report) {
        if (!host.loader.isFabricLike()) return null;
        boolean needed = false;
        for (Decision decision : decisions) {
            if (decision.route() == Route.SKIP || decision.mod() == null) continue;
            ModInfo mod = decision.mod();
            boolean isIt = mod.id.equals("fabric-api") || mod.id.equals("fabric") || mod.provides.contains("fabric");
            if (isIt && decision.route() == Route.NATIVE) return null;
            for (String id : mod.requiredIds()) needed |= id.startsWith("fabric") && !id.equals("fabricloader");
        }
        if (!needed) return null;
        try {
            Path file = new FabricApi(new Fetcher(Fetcher.defaultCache())).forGame(host.game);
            report.remark("Fabric API for this version was added, because some of these mods need it.");
            return file;
        } catch (MissingData e) {
            report.remark("Some of these mods need Fabric API. " + e.getMessage());
            return null;
        }
    }

    private static Map<Decision, Translations.Outcome> translate(Translations translations, List<Decision> foreign) {
        // A pool of our own: threads started here would otherwise stay around and see the wrong classes later.
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
        try {
            Map<Decision, Future<Translations.Outcome>> running = new LinkedHashMap<>();
            for (Decision decision : foreign) running.put(decision, pool.submit(() -> translations.translate(decision)));
            Map<Decision, Translations.Outcome> done = new LinkedHashMap<>();
            for (Map.Entry<Decision, Future<Translations.Outcome>> entry : running.entrySet()) {
                done.put(entry.getKey(), entry.getValue().get());
            }
            return dropIncomplete(translations.present(), done);
        } catch (InterruptedException | ExecutionException e) {
            throw new IllegalStateException(e);
        } finally {
            pool.shutdown();
        }
    }

    /** A loader refuses to start when a mod lacks another it needs, so such mods stay out, and then those that need them. */
    private static Map<Decision, Translations.Outcome> dropIncomplete(Set<String> present, Map<Decision, Translations.Outcome> done) {
        for (boolean again = true; again; ) {
            again = false;
            Set<String> ids = new HashSet<>(present);
            for (Map.Entry<Decision, Translations.Outcome> entry : done.entrySet()) {
                if (entry.getValue().file == null) continue;
                ids.add(entry.getKey().mod().id);
                ids.addAll(entry.getKey().mod().provides);
            }
            for (Map.Entry<Decision, Translations.Outcome> entry : done.entrySet()) {
                if (entry.getValue().file == null) continue;
                for (String id : entry.getKey().mod().requiredIds()) {
                    if (ids.contains(id) || id.startsWith("fabric") || id.equals("quilt_loader") || id.equals("forge") || id.equals("neoforge")) continue;
                    entry.setValue(new Translations.Outcome(Status.SKIPPED, Collections.singletonList(
                            "It needs the mod \"" + id + "\", which is not here or did not work."), null, Collections.<String>emptySet()));
                    again = true;
                    break;
                }
            }
        }
        return done;
    }

    /** What would happen to each mod, going by what they say about themselves. Changes nothing. */
    public static Report forecast(Host host) throws IOException {
        Report report = new Report(Main.version(), host);
        report.setForecast();
        for (Decision decision : Planner.plan(host, read(new ModsFolder(host)))) {
            Status status = decision.route() == Route.NATIVE ? Status.NATIVE : decision.route() == Route.TRANSLATE ? Status.TRANSLATED : Status.SKIPPED;
            report.add(entry(decision, status, decision.reason().isEmpty() ? Collections.<String>emptyList()
                    : Collections.singletonList(decision.reason())));
        }
        return report;
    }

    private static List<ModFile> read(ModsFolder source) throws IOException {
        List<ModFile> files = new ArrayList<>();
        for (Path path : source.files()) {
            files.add(ModReader.read(path));
        }
        return files;
    }

    private static Report.Entry entry(Decision decision, Status status, List<String> notes) {
        ModFile file = decision.file();
        ModInfo mod = decision.mod();
        long size;
        try {
            size = Files.size(file.path());
        } catch (IOException e) {
            size = 0;
        }
        return new Report.Entry(file.fileName(), size, mod == null ? "" : mod.id, mod == null ? "" : mod.title(),
                mod == null ? "" : mod.version, mod == null ? "" : mod.loader.title,
                decision.madeFor() == null ? "" : decision.madeFor().toString(), status, notes);
    }

    private static void write(Host host, Report report) throws IOException {
        Path folder = Files.createDirectories(host.gameDir.resolve("ultimate-loader"));
        Files.write(folder.resolve("report.json"), report.toJson().getBytes(StandardCharsets.UTF_8));
        Files.write(folder.resolve("report.txt"), report.toText().getBytes(StandardCharsets.UTF_8));
        for (String line : report.toText().split("\n")) {
            if (!line.isEmpty()) say(line);
        }
    }

    static void say(String text) {
        System.out.println("[Ultimate Loader] " + text);
    }
}
