package io.github.gmwester.ultimateloader.names;

import io.github.gmwester.ultimateloader.version.McVersion;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** What everything in one version of the game is called, in every set of names we have for it. */
public final class NameTable {
    /** One class and its members, which are filed under their names in the game file. */
    public static final class ClassNames {
        private final String[] names = new String[Namespace.values().length];
        final Map<String, MemberNames> methods = new LinkedHashMap<>();
        final Map<String, MemberNames> fields = new LinkedHashMap<>();
        @SuppressWarnings({"unchecked", "rawtypes"})
        private final Map<String, MemberNames>[] byName = new Map[Namespace.values().length * 2];

        ClassNames(String official) {
            names[Namespace.OFFICIAL.ordinal()] = official;
        }

        public String name(Namespace namespace) {
            String name = names[namespace.ordinal()];
            if (name == null && namespace == Namespace.SRG) {
                name = names[Namespace.MOJANG.ordinal()]; // Forge uses Mojang's class names since 1.17
            }
            return name != null ? name : names[Namespace.OFFICIAL.ordinal()];
        }

        public Collection<MemberNames> methods() {
            return methods.values();
        }

        public Collection<MemberNames> fields() {
            return fields.values();
        }

        MemberNames method(Namespace namespace, String name, String officialDesc) {
            return index(namespace.ordinal(), methods, namespace, true).get(name + officialDesc);
        }

        MemberNames field(Namespace namespace, String name) {
            return index(namespace.ordinal() + Namespace.values().length, fields, namespace, false).get(name);
        }

        private synchronized Map<String, MemberNames> index(int slot, Map<String, MemberNames> members, Namespace namespace, boolean withDesc) {
            Map<String, MemberNames> index = byName[slot];
            if (index == null) {
                index = new HashMap<>();
                for (MemberNames member : members.values()) {
                    index.put(withDesc ? member.name(namespace) + member.desc() : member.name(namespace), member);
                }
                byName[slot] = index;
            }
            return index;
        }
    }

    private final McVersion version;
    private final Map<String, ClassNames> classes = new LinkedHashMap<>();
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final Map<String, ClassNames>[] byName = new Map[Namespace.values().length];
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final Map<String, MemberNames>[] byId = new Map[Namespace.values().length * 2];

    public NameTable(McVersion version) {
        this.version = version;
    }

    public McVersion version() {
        return version;
    }

    public Collection<ClassNames> classes() {
        return classes.values();
    }

    // Filling the table. Readers do this once, before anything is looked up.

    ClassNames classFor(String official) {
        ClassNames c = classes.get(official);
        if (c == null) classes.put(official, c = new ClassNames(official));
        return c;
    }

    ClassNames classFor(String official, Namespace namespace, String name) {
        ClassNames c = classFor(official);
        c.names[namespace.ordinal()] = name;
        return c;
    }

    static MemberNames methodFor(ClassNames owner, String official, String desc) {
        MemberNames m = owner.methods.get(official + desc);
        if (m == null) owner.methods.put(official + desc, m = new MemberNames(owner, official, desc));
        return m;
    }

    static MemberNames fieldFor(ClassNames owner, String official, String desc) {
        MemberNames f = owner.fields.get(official);
        if (f == null) owner.fields.put(official, f = new MemberNames(owner, official, desc));
        return f;
    }

    // Looking things up.

    /** Returns null when this version has no such class. */
    public synchronized ClassNames find(Namespace namespace, String name) {
        Map<String, ClassNames> index = byName[namespace.ordinal()];
        if (index == null) {
            index = new HashMap<>();
            for (ClassNames c : classes.values()) index.put(c.name(namespace), c);
            byName[namespace.ordinal()] = index;
        }
        return index.get(name);
    }

    /** A class that is not Minecraft's keeps its name. */
    public String mapClass(Namespace from, Namespace to, String name) {
        ClassNames c = find(from, name);
        if (c != null) return c.name(to);
        int nested = name.lastIndexOf('$');
        if (nested > 0) {
            String outer = name.substring(0, nested);
            String mapped = mapClass(from, to, outer);
            if (!mapped.equals(outer)) return mapped + name.substring(nested);
        }
        return name;
    }

    /** Works on method and field types alike. */
    public String mapDesc(Namespace from, Namespace to, String desc) {
        if (from == to || desc.indexOf('L') < 0) return desc;
        StringBuilder out = new StringBuilder(desc.length() + 16);
        for (int i = 0; i < desc.length(); i++) {
            char c = desc.charAt(i);
            if (c != 'L') {
                out.append(c);
                continue;
            }
            int end = desc.indexOf(';', i);
            out.append('L').append(mapClass(from, to, desc.substring(i + 1, end))).append(';');
            i = end;
        }
        return out.toString();
    }

    /** The method as declared in exactly this class, or null. */
    public MemberNames method(Namespace namespace, String owner, String name, String desc) {
        ClassNames c = find(namespace, owner);
        return c == null ? null : c.method(namespace, name, mapDesc(namespace, Namespace.OFFICIAL, desc));
    }

    /** The field as declared in exactly this class, or null. */
    public MemberNames field(Namespace namespace, String owner, String name) {
        ClassNames c = find(namespace, owner);
        return c == null ? null : c.field(namespace, name);
    }

    /** Fabric's and Forge's ids say which method is meant all by themselves. */
    public MemberNames methodWithId(Namespace namespace, String id) {
        return ids(namespace, true).get(id);
    }

    public MemberNames fieldWithId(Namespace namespace, String id) {
        return ids(namespace, false).get(id);
    }

    private synchronized Map<String, MemberNames> ids(Namespace namespace, boolean methods) {
        int slot = namespace.ordinal() + (methods ? 0 : Namespace.values().length);
        Map<String, MemberNames> index = byId[slot];
        if (index == null) {
            index = new HashMap<>();
            for (ClassNames c : classes.values()) {
                for (MemberNames m : (methods ? c.methods : c.fields).values()) {
                    if (!m.isNamed(namespace)) continue;
                    MemberNames known = index.get(m.name(namespace));
                    // Forge lists a method again in every class that overrides it. Prefer the entry others know too.
                    if (known == null || !known.isNamed(Namespace.INTERMEDIARY) && m.isNamed(Namespace.INTERMEDIARY)) index.put(m.name(namespace), m);
                }
            }
            byId[slot] = index;
        }
        return index;
    }
}
