package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.link.Universe;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.net.MissingData;
import io.github.gmwester.ultimateloader.translate.Evidence;
import io.github.gmwester.ultimateloader.translate.Origin;
import io.github.gmwester.ultimateloader.version.McVersion;
import io.github.gmwester.ultimateloader.version.Releases;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Finds out which version of the game a mod was really built with. What a mod says about that is often far too generous. */
final class MadeFor {
    /** Looking at a version costs a download when it is the first time. */
    private static final int MOST = 5;
    /** Versions that many mods were made for. One of them is close to any other. */
    private static final List<String> USUAL = java.util.Arrays.asList("1.21.1", "1.20.1", "1.21.11", "1.20.4", "1.21.4", "1.19.2", "1.18.2", "1.16.5", "1.20.6", "1.21.8", "26.2", "26.4.1", "26.1.2", "1.19.4", "1.12.2");

    private final Universe universe;

    MadeFor(Universe universe) {
        this.universe = universe;
    }

    /**
     * @param planned the version to stay with unless there is something better, or null
     * @param not a version that is known not to fit, or null
     */
    McVersion find(ModFile file, ModInfo mod, McVersion planned, McVersion not) throws MissingData {
        Set<String> ids = mod.loader.isFabricLike() ? Evidence.ids(file.path()) : Evidence.srgIds(file.path());
        Namespace names = ids.isEmpty() ? Namespace.MOJANG : mod.loader.isFabricLike() ? Namespace.INTERMEDIARY : Namespace.SRG;
        List<McVersion> claimed = mod.game.releases();
        List<McVersion> possible = possible(mod, names, ids, claimed);
        // A mod that uses nothing of the game with a name to go by gives no clue.
        if (possible.isEmpty() && !ids.isEmpty()) possible = possible(mod, names, ids, Releases.all());
        possible.remove(not);
        if (possible.isEmpty()) return planned;

        List<McVersion> likely = new ArrayList<>();
        if (possible.contains(planned)) likely.add(planned);
        for (McVersion hint : Origin.hints(file.fileName(), mod.version)) {
            if (possible.contains(hint) && !likely.contains(hint)) likely.add(hint);
        }
        for (String usual : mod.game.isUnknown() ? USUAL : new ArrayList<String>()) {
            McVersion version = McVersion.parse(usual);
            if (possible.contains(version) && !likely.contains(version)) likely.add(version);
        }
        McVersion earliest = mod.loader.isFabricLike() ? Origin.earliest(ids) : null;
        for (McVersion version : possible) {
            if (likely.size() < MOST && !likely.contains(version) && (earliest == null || version.compareTo(earliest) >= 0)) likely.add(version);
        }
        McVersion best = null;
        int fewest = Integer.MAX_VALUE;
        MissingData problem = null;
        for (McVersion version : likely) {
            int absent;
            try {
                absent = ids.isEmpty() ? Evidence.missing(file.path(), universe.game(version, names), name -> false).size() : universe.absentIds(version, names, ids);
            } catch (MissingData e) {
                problem = e; // it may still be another one
                continue;
            }
            if (absent < fewest) {
                best = version;
                fewest = absent;
            }
            if (absent == 0) break;
        }
        if (best == null && problem != null) throw problem;
        return best;
    }

    private static List<McVersion> possible(ModInfo mod, Namespace names, Set<String> ids, List<McVersion> among) {
        List<McVersion> possible = new ArrayList<>();
        boolean longIds = false;
        for (String id : ids) longIds |= id.startsWith("func_") || id.startsWith("field_") && names == Namespace.SRG;
        for (McVersion version : among) {
            if (Universe.namesAtRuntime(mod.loader, version) != names) continue;
            // Forge's ids got shorter with 1.17.
            if (names == Namespace.SRG && longIds != version.before("1.17")) continue;
            if (names == Namespace.INTERMEDIARY && version.before("1.14")) continue;
            possible.add(version);
        }
        return possible;
    }
}
