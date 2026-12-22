package io.github.gmwester.ultimateloader.link;

import io.github.gmwester.ultimateloader.names.MemberNames;
import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.Namespace;

/** From one version to another, under names that are ids and stay the same between versions. */
public final class AcrossIds extends NameMap {
    private final NameTable from;
    private final NameTable to;
    private final Namespace ids;

    public AcrossIds(NameTable from, NameTable to, Namespace ids) {
        this.from = from;
        this.to = to;
        this.ids = ids;
    }

    @Override
    public String cls(String name) {
        if (to.find(ids, name) != null) return name;
        if (from.find(ids, name) != null || name.matches("(?:net/minecraft/)?class_\\d+(?:\\$class_\\d+)*")) return null;
        int nested = name.lastIndexOf('$');
        if (nested > 0 && from.find(ids, name.substring(0, nested)) != null && cls(name.substring(0, nested)) == null) return null;
        return name;
    }

    @Override
    public Target method(String owner, String name, String desc) {
        MemberNames found = to.methodWithId(ids, name);
        if (found != null) return new Target(found.owner(ids), name, to.mapDesc(Namespace.OFFICIAL, ids, found.desc()));
        if (from.methodWithId(ids, name) != null || looksLikeId(name, "method_", "func_")) return null;
        // A name the game never hid. Whether it is still there is for the caller to check.
        String there = cls(owner);
        return there == null ? null : new Target(there, name, desc(desc));
    }

    @Override
    public Target field(String owner, String name, String desc) {
        MemberNames found = to.fieldWithId(ids, name);
        if (found != null) {
            return new Target(found.owner(ids), name, found.desc() == null ? desc(desc) : to.mapDesc(Namespace.OFFICIAL, ids, found.desc()));
        }
        if (from.fieldWithId(ids, name) != null || looksLikeId(name, "field_", "field_")) return null;
        String there = cls(owner);
        return there == null ? null : new Target(there, name, desc(desc));
    }

    private boolean looksLikeId(String name, String fabric, String forge) {
        String prefix = ids == Namespace.INTERMEDIARY ? fabric : forge;
        return name.startsWith(prefix) && name.length() > prefix.length() && Character.isDigit(name.charAt(prefix.length()));
    }
}
