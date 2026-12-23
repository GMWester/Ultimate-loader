package io.github.gmwester.ultimateloader.plan;

import io.github.gmwester.ultimateloader.host.Host;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.mod.ModFile;
import io.github.gmwester.ultimateloader.mod.ModInfo;
import io.github.gmwester.ultimateloader.version.McVersion;
import io.github.gmwester.ultimateloader.version.Releases;
import io.github.gmwester.ultimateloader.version.VersionRange;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Decides, from what each mod says about itself, how to get it running on the host. */
public final class Planner {
    private Planner() {}

    public static List<Decision> plan(Host host, List<ModFile> files) {
        List<Decision> decisions = new ArrayList<>();
        for (ModFile file : files) {
            decisions.add(decide(host, file));
        }
        dropRepeats(host, decisions);
        return decisions;
    }

    private static Decision decide(Host host, ModFile file) {
        if (file.problem() != null) {
            return new Decision(file, null, null, Route.SKIP, file.problem());
        }
        if (file.identities().isEmpty()) {
            return new Decision(file, null, null, Route.NATIVE, "");
        }
        Decision best = null;
        for (ModInfo mod : file.identities()) {
            Decision option = decide(host, file, mod);
            if (best == null || rank(host, option) < rank(host, best)) best = option;
        }
        return best;
    }

    private static Decision decide(Host host, ModFile file, ModInfo mod) {
        McVersion madeFor = closest(mod.game, host.game);
        if (mod.game.contains(host.game) && host.runs(mod.loader)) {
            return new Decision(file, mod, host.game, Route.NATIVE, "");
        }
        switch (mod.loader) {
            case LITELOADER:
            case MODLOADER:
                // These sit on top of Forge or next to it, so whether they are installed cannot be seen from here.
                if (mod.game.contains(host.game)) return new Decision(file, mod, host.game, Route.NATIVE, "");
                return new Decision(file, mod, madeFor, Route.SKIP, "This is a " + mod.loader.title + " mod for Minecraft "
                        + mod.game + ". Mods for that loader only run on the version they were made for.");
            case RIFT:
                return new Decision(file, mod, madeFor, Route.SKIP, "This is a Rift mod. Rift was given up after Minecraft 1.13.2 "
                        + "and its mods cannot be translated.");
            case FABRIC:
            case QUILT:
                if (host.loader.isForgeLike() && host.game.before("1.14")) {
                    return new Decision(file, mod, madeFor, Route.SKIP, "This is a " + mod.loader.title + " mod. These begin with Minecraft 1.14, and between "
                            + host.game + " and that version nearly everything they build on was replaced.");
                }
                break;
            case FORGE:
            case NEOFORGE:
                if (host.loader.isFabricLike()) {
                    return new Decision(file, mod, madeFor, Route.SKIP, "This is a " + mod.loader.title + " mod and it needs the changes "
                            + mod.loader.title + " makes to the game. Switch this instance to Forge or NeoForge to use it.");
                }
                break;
            default:
        }
        return new Decision(file, mod, madeFor, Route.TRANSLATE, "");
    }

    /** Of the versions a mod supports, the one nearest to the host. */
    static McVersion closest(VersionRange range, McVersion host) {
        if (range.isUnknown() || range.contains(host)) return host;
        McVersion below = null;
        for (McVersion release : Releases.all()) {
            if (!range.contains(release)) continue;
            if (release.compareTo(host) > 0) return below == null ? release : below;
            below = release;
        }
        return below;
    }

    /** Lower is better. */
    private static int rank(Host host, Decision decision) {
        if (decision.mod() == null) return 100;
        Loader loader = decision.mod().loader;
        int byLoader = loader == host.loader ? 0 : loader.isForgeLike() == host.loader.isForgeLike() ? 1 : 2;
        switch (decision.route()) {
            case NATIVE: return byLoader;
            case TRANSLATE: return 10 + byLoader * 2 + (host.game.equals(decision.madeFor()) ? 0 : 1);
            default: return 50 + byLoader;
        }
    }

    private static void dropRepeats(Host host, List<Decision> decisions) {
        Map<String, Integer> bestById = new HashMap<>();
        for (int i = 0; i < decisions.size(); i++) {
            Decision decision = decisions.get(i);
            if (decision.mod() == null || decision.route() == Route.SKIP || decision.mod().id.isEmpty()) continue;
            Integer best = bestById.get(decision.mod().id);
            if (best == null || better(host, decision, decisions.get(best))) bestById.put(decision.mod().id, i);
        }
        for (int i = 0; i < decisions.size(); i++) {
            Decision decision = decisions.get(i);
            Integer best = decision.mod() == null ? null : bestById.get(decision.mod().id);
            // Two files made for this exact game are the loader's business. It knows how to choose.
            if (best == null || best == i || decision.route() == Route.NATIVE) continue;
            decisions.set(i, decision.skippedBecause(decisions.get(best).file().fileName()
                    + " is a better match for this game and provides the same mod."));
        }
    }

    private static boolean better(Host host, Decision one, Decision other) {
        int ranks = Integer.compare(rank(host, one), rank(host, other));
        if (ranks != 0) return ranks < 0;
        if (one.madeFor() != null && other.madeFor() != null && !one.madeFor().equals(other.madeFor())) {
            return one.madeFor().compareTo(other.madeFor()) > 0 == one.madeFor().compareTo(host.game) <= 0;
        }
        McVersion a = McVersion.parse(one.mod().version);
        McVersion b = McVersion.parse(other.mod().version);
        return a != null && b != null && a.compareTo(b) > 0;
    }
}
