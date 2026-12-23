package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.mod.ModReader;
import io.github.gmwester.ultimateloader.net.Fetcher;
import io.github.gmwester.ultimateloader.net.Published;
import io.github.gmwester.ultimateloader.plan.Decision;
import io.github.gmwester.ultimateloader.plan.Route;
import io.github.gmwester.ultimateloader.util.Files2;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** For a few mods the build their authors made for the host takes the place of a translation. */
final class Twins {
    private final Map<String, String> projects = new HashMap<>();
    /** By id, those that are used. */
    final Map<String, ModFile> found = new TreeMap<>();

    Twins() {
        try (InputStream in = Twins.class.getResourceAsStream("twins.txt")) {
            for (String line : new String(Files2.readAll(in), StandardCharsets.UTF_8).split("\\R")) {
                String[] parts = line.replaceAll("#.*", "").trim().split("\\s+");
                if (parts.length == 2) projects.put(parts[0], parts[1]);
            }
        } catch (IOException e) {
            throw new IllegalStateException("The loader file is damaged: twins.txt", e);
        }
    }

    /** Looks for them, and takes the translations out of the plan where there is one. Without a connection everything stays as it was. */
    void find(Host host, List<Decision> decisions) {
        for (int i = 0; i < decisions.size(); i++) {
            Decision decision = decisions.get(i);
            ModInfo mod = decision.mod();
            String project = decision.route() != Route.TRANSLATE || mod == null || !host.runs(mod.loader) ? null : projects.get(mod.id);
            if (project == null) continue;
            try {
                if (!found.containsKey(mod.id)) found.put(mod.id, ModReader.read(new Published(new Fetcher(Fetcher.defaultCache())).forGame(project, host.loader, host.game)));
                decisions.set(i, decision.skippedBecause("The build its authors made for this game is used instead."));
            } catch (IOException e) {
                // Then a translation has to do.
            }
        }
    }
}
