package io.github.gmwester.ultimateloader.link;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.names.MemberNames;
import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.Namespace;

/** From one set of names to another, within one version of the game. */
public final class SameVersion extends NameMap {
    private final NameTable table;
    private final Namespace from;
    private final Namespace to;
    private final GameIndex tree;

    /** For sets of names that are ids, which say which method is meant all by themselves. */
    public SameVersion(NameTable table, Namespace from, Namespace to) {
        this(table, from, to, null);
    }

    /** @param tree the game under the names in {@code from}, needed when those are Mojang's */
    public SameVersion(NameTable table, Namespace from, Namespace to, GameIndex tree) {
        this.table = table;
        this.from = from;
        this.to = to;
        this.tree = tree;
    }

    @Override
    public String cls(String name) {
        return table.mapClass(from, to, name);
    }

    @Override
    public Target method(String owner, String name, String desc) {
        MemberNames found = table.method(from, owner, name, desc);
        if ((found == null || !found.isNamed(to)) && isId(name)) {
            MemberNames byId = table.methodWithId(from, name);
            if (byId != null) found = byId;
        }
        if ((found == null || !found.isNamed(to)) && tree != null && name.charAt(0) != '<') {
            for (ClassInfo above : tree.lineage(owner)) {
                MemberNames candidate = table.method(from, above.name, name, desc);
                if (candidate == null) continue;
                if (found == null) found = candidate;
                if (candidate.isNamed(to)) {
                    found = candidate;
                    break;
                }
            }
        }
        if (found == null) return new Target(cls(owner), name, table.mapDesc(from, to, desc));
        return new Target(found.owner(to), found.name(to), table.mapDesc(Namespace.OFFICIAL, to, found.desc()));
    }

    @Override
    public Target field(String owner, String name, String desc) {
        MemberNames found = table.field(from, owner, name);
        if (found == null && isId(name)) found = table.fieldWithId(from, name);
        if (found == null && tree != null) {
            for (ClassInfo above : tree.lineage(owner)) {
                found = table.field(from, above.name, name);
                if (found != null) break;
            }
        }
        if (found == null) return new Target(cls(owner), name, table.mapDesc(from, to, desc));
        // Forge's tables leave the type of a field out, and then the mod's own idea of it has to do.
        String type = found.desc() == null ? table.mapDesc(from, to, desc) : table.mapDesc(Namespace.OFFICIAL, to, found.desc());
        return new Target(found.owner(to), found.name(to), type);
    }

    private boolean isId(String name) {
        return from == Namespace.INTERMEDIARY || from == Namespace.SRG && name.indexOf('_') > 0;
    }
}
