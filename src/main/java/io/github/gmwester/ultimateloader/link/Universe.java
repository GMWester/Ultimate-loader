package io.github.gmwester.ultimateloader.link;

import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.game.Renamed;
import io.github.gmwester.ultimateloader.mod.Loader;
import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.net.GameFiles;
import io.github.gmwester.ultimateloader.net.MissingData;
import io.github.gmwester.ultimateloader.version.McVersion;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the way from the names in one version of the game to those in any other. Up to 1.21.11 the
 * way leads over ids that stay the same. From 26.1 on nothing is hidden and names are compared, and
 * 1.21.11, which has both, is where the two meet.
 */
public final class Universe {
    private static final McVersion FIRST_OPEN = McVersion.parse("26.1-");
    private static final McVersion LAST_HIDDEN = McVersion.parse("1.21.11");
    /** Mojang publishes its names from here on. */
    private static final String FIRST_NAMED = "1.14.4";

    private final GameFiles files;
    private final Map<McVersion, NameTable> tables = new HashMap<>();
    private final Map<McVersion, Map<Namespace, Boolean>> loaded = new HashMap<>();
    private final Map<String, GameIndex> games = new HashMap<>();
    private final Map<NameTable, Set<String>> classIds = new HashMap<>();

    public Universe(GameFiles files) {
        this.files = files;
    }

    /** What a mod for this loader calls things once the game runs. */
    public static Namespace namesAtRuntime(Loader loader, McVersion version) {
        if (!isHidden(version)) return Namespace.MOJANG;
        if (loader.isFabricLike()) return Namespace.INTERMEDIARY;
        String firstOpen = loader == Loader.NEOFORGE ? "1.20.2" : "1.20.6";
        return version.atLeast(firstOpen) ? Namespace.MOJANG : Namespace.SRG;
    }

    /** Whether the game file of a version has scrambled names in it. */
    public static boolean isHidden(McVersion version) {
        return version.compareTo(FIRST_OPEN) < 0;
    }

    /** The table for a version with at least the given sets of names in it. */
    public synchronized NameTable table(McVersion version, Namespace... wanted) throws MissingData {
        NameTable table = tables.get(version);
        if (table == null) tables.put(version, table = new NameTable(version));
        Map<Namespace, Boolean> done = loaded.computeIfAbsent(version, v -> new EnumMap<>(Namespace.class));
        List<Namespace> needed = new ArrayList<>(java.util.Arrays.asList(wanted));
        // Since 1.17 Forge's table has no class names of its own and relies on Mojang's.
        if (needed.contains(Namespace.SRG) && version.atLeast("1.16.5") && !needed.contains(Namespace.MOJANG)) needed.add(Namespace.MOJANG);
        for (Namespace namespace : needed) {
            if (namespace == Namespace.OFFICIAL || done.containsKey(namespace)) continue;
            if (!done.isEmpty()) {
                // Lookups cache what they have seen, so a table is never added to once it is in use.
                NameTable fresh = new NameTable(version);
                for (Namespace before : done.keySet()) files.read(version, before, fresh);
                tables.put(version, table = fresh);
            }
            files.read(version, namespace, table);
            done.put(namespace, true);
        }
        return table;
    }

    /** Whether a version has a class, on the client or the server. */
    public boolean has(McVersion version, Namespace names, String name) {
        if (!isHidden(version)) return false;
        try {
            return table(version, names).find(names, name) != null;
        } catch (MissingData e) {
            return true; // unknown, and not worth a false alarm
        }
    }

    /** How many of Fabric's or Forge's ids a version does not have. */
    public int absentIds(McVersion version, Namespace names, Set<String> ids) throws MissingData {
        NameTable table = table(version, names);
        int absent = 0;
        if (names == Namespace.SRG) {
            for (String id : ids) {
                boolean method = id.startsWith("m_") || id.startsWith("func_");
                if ((method ? table.methodWithId(names, id) : table.fieldWithId(names, id)) == null) absent++;
            }
            return absent;
        }
        for (String id : ids) {
            boolean there = id.startsWith("class_") ? knownClassIds(table).contains(id) : id.startsWith("field_")
                    ? table.fieldWithId(Namespace.INTERMEDIARY, id) != null
                    : table.methodWithId(Namespace.INTERMEDIARY, id) != null || table.fieldWithId(Namespace.INTERMEDIARY, id) != null;
            if (!there) absent++;
        }
        return absent;
    }

    private synchronized Set<String> knownClassIds(NameTable table) {
        return classIds.computeIfAbsent(table, t -> {
            Set<String> ids = new HashSet<>();
            for (NameTable.ClassNames c : t.classes()) {
                String name = c.name(Namespace.INTERMEDIARY);
                ids.add(name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('$')) + 1));
            }
            return ids;
        });
    }

    /** The game file as Mojang offers it. */
    public Path client(McVersion version) throws MissingData {
        return files.client(version);
    }

    /** The game as it was released, seen under one set of names. */
    public synchronized GameIndex game(McVersion version, Namespace names) throws MissingData {
        String key = version + " " + names;
        GameIndex index = games.get(key);
        if (index == null) {
            JarSet jar = new JarSet(files.client(version));
            index = isHidden(version) ? new GameIndex(new Renamed(jar, table(version, names), names)) : new GameIndex(jar);
            games.put(key, index);
        }
        return index;
    }

    public NameMap between(Namespace from, McVersion x, Namespace to, McVersion y) throws MissingData {
        List<NameMap> steps = new ArrayList<>();
        if (isHidden(x) && isHidden(y)) {
            hidden(steps, from, x, to, y);
        } else if (isHidden(x)) {
            hidden(steps, from, x, Namespace.MOJANG, LAST_HIDDEN);
            open(steps, LAST_HIDDEN, y);
        } else if (isHidden(y)) {
            open(steps, x, LAST_HIDDEN);
            hidden(steps, Namespace.MOJANG, LAST_HIDDEN, to, y);
        } else {
            open(steps, x, y);
        }
        return new Chain(steps.toArray(new NameMap[0]));
    }

    private void hidden(List<NameMap> steps, Namespace from, McVersion x, Namespace to, McVersion y) throws MissingData {
        if (x.equals(y) && from == to) return;
        Namespace ids = Namespace.INTERMEDIARY;
        // Both tables first: adding a set of names later would replace them.
        NameTable a = table(x, from, ids);
        NameTable b = table(y, to, ids);
        if (x.equals(y)) a = b = table(x, from, to, ids);
        if (from != ids) steps.add(new SameVersion(a, from, ids, from == Namespace.MOJANG ? game(x, from) : null));
        if (!x.equals(y)) steps.add(byIds(x, a, y, b, ids));
        if (to != ids) steps.add(new SameVersion(b, ids, to));
    }

    /** By id, and where one is missing, by the name Mojang uses: something that moves to another class gets a new id but keeps its name. */
    private NameMap byIds(McVersion x, NameTable a, McVersion y, NameTable b, Namespace ids) throws MissingData {
        NameMap direct = new AcrossIds(a, b, ids);
        if (x.before(FIRST_NAMED) || y.before(FIRST_NAMED)) return direct;
        try {
            Namespace real = Namespace.MOJANG;
            GameIndex old = game(x, real);
            GameIndex now = game(y, real);
            NameTable tx = table(x, real, ids);
            NameTable ty = table(y, real, ids);
            return new SecondOpinion(direct, new Known(tx, ids, new Chain(new SameVersion(tx, ids, real),
                    new AcrossNames(old.asSource().names(), old, now.asSource().names(), now), new SameVersion(ty, real, ids, now)), ty));
        } catch (MissingData e) {
            return direct; // less is found, but most is
        }
    }

    /** Only asks about things that really are the old game's, and only takes answers that really are the new one's. */
    private static final class Known extends NameMap {
        private final NameTable from;
        private final Namespace ids;
        private final NameMap next;
        private final NameTable to;

        Known(NameTable from, Namespace ids, NameMap next, NameTable to) {
            this.from = from;
            this.ids = ids;
            this.next = next;
            this.to = to;
        }

        @Override
        public String cls(String name) {
            String there = from.find(ids, name) == null ? null : next.cls(name);
            return there == null || to.find(ids, there) == null ? null : there;
        }

        @Override
        public Target method(String owner, String name, String desc) {
            if (from.methodWithId(ids, name) == null) return null;
            // The class a method is called on says more about where it went than the one that declared it.
            String declared = from.methodWithId(ids, name).owner(ids);
            Target there = next.method(from.find(ids, owner) != null ? owner : declared, name, desc);
            return there == null || to.methodWithId(ids, there.name) == null ? null : there;
        }

        @Override
        public Target field(String owner, String name, String desc) {
            if (from.fieldWithId(ids, name) == null) return null;
            String declared = from.fieldWithId(ids, name).owner(ids);
            Target there = next.field(from.find(ids, owner) != null ? owner : declared, name, desc);
            return there == null || to.fieldWithId(ids, there.name) == null ? null : there;
        }
    }

    private void open(List<NameMap> steps, McVersion x, McVersion y) throws MissingData {
        if (x.equals(y)) return;
        GameIndex a = game(x, Namespace.MOJANG);
        GameIndex b = game(y, Namespace.MOJANG);
        steps.add(new AcrossNames(a.asSource().names(), a, b.asSource().names(), b));
    }
}
