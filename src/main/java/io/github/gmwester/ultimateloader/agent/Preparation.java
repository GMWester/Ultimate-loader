package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.Main;
import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.host.HostDetector;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.plan.Planner;
import io.github.gmwester.ultimateloader.plan.Route;
import io.github.gmwester.ultimateloader.report.Report;
import io.github.gmwester.ultimateloader.report.Status;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/** Everything that happens between the player pressing play and the game starting. */
public final class Preparation {
    private static final String[] SETTINGS = {"fabric.modsFolder", "loader.modsDir", FolderRedirect.MODS, FolderRedirect.ROOT};

    private final Properties system;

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
        for (Decision decision : Planner.plan(host, read(source))) {
            if (decision.route() == Route.NATIVE) {
                ModsFolder.place(decision.file().path(), source.placeFor(decision.file().path(), folder));
                report.add(entry(decision, Status.NATIVE, Collections.<String>emptyList()));
            } else {
                String why = decision.route() == Route.SKIP ? decision.reason() : "This mod cannot be translated yet.";
                report.add(entry(decision, Status.SKIPPED, Collections.singletonList(why)));
            }
        }
        write(host, report);
        system.setProperty("fabric.modsFolder", folder.toString());
        system.setProperty("loader.modsDir", folder.toString());
        system.setProperty(FolderRedirect.MODS, folder.toString());
        system.setProperty(FolderRedirect.ROOT, folder.getParent().toString());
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
