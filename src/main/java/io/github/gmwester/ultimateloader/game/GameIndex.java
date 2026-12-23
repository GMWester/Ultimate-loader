package io.github.gmwester.ultimateloader.game;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Answers questions about classes: does it exist, what does it have, where does a member come from. */
public final class GameIndex {
    /** Sources that already know their classes by outline and need no class file read. */
    public interface Outlines extends ClassSource {
        ClassInfo outline(String name);
    }

    private final List<ClassSource> sources;
    private final Map<String, ClassInfo> known = new HashMap<>();
    private final Set<String> missing = new HashSet<>();
    private Set<String> fixed = java.util.Collections.emptySet();
    private Added added = new Added();

    /** Earlier sources win. Java's own classes are always included, after all of them. */
    public GameIndex(ClassSource... sources) {
        this.sources = Arrays.asList(sources);
    }

    /** Marks classes that mixins cannot change on this host. */
    public void fix(Set<String> classes) {
        fixed = classes;
    }

    /** Takes into account what mods add to these classes. */
    public synchronized GameIndex with(Added more) {
        added.include(more);
        known.clear();
        missing.clear();
        return this;
    }

    public boolean isFixed(String name) {
        return fixed.contains(name);
    }

    /** This index as one source among others for a wider one. */
    public ClassSource asSource() {
        return new Outlines() {
            @Override
            public ClassInfo outline(String name) {
                return isJavas(name) ? null : get(name);
            }

            @Override
            public byte[] find(String name) {
                for (ClassSource source : sources) {
                    byte[] content = source.find(name);
                    if (content != null) return content;
                }
                return null;
            }

            @Override
            public Set<String> names() {
                Set<String> names = new HashSet<>();
                for (ClassSource source : sources) names.addAll(source.names());
                return names;
            }
        };
    }

    /** Returns null when no source has the class. */
    public synchronized ClassInfo get(String name) {
        ClassInfo info = known.get(name);
        if (info != null || missing.contains(name)) return info;
        for (ClassSource source : sources) {
            if (source instanceof Outlines) {
                info = ((Outlines) source).outline(name);
            } else {
                byte[] content = source.find(name);
                info = content == null ? null : readable(content);
            }
            if (info != null) break;
        }
        if (info == null) info = java(name);
        if (info != null && added.interfaces().containsKey(name)) info = info.with(added.interfaces().get(name));
        if (info == null) missing.add(name);
        else known.put(name, info);
        return info;
    }

    private static ClassInfo readable(byte[] content) {
        try {
            return ClassInfo.read(content);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static ClassInfo java(String name) {
        try (InputStream in = ClassLoader.getSystemResourceAsStream(name + ".class")) {
            if (in == null || !isJavas(name)) return null;
            return ClassInfo.read(io.github.gmwester.ultimateloader.util.Files2.readAll(in));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Whether a class is part of Java itself. */
    public static boolean isJavas(String name) {
        return name.startsWith("java/") || name.startsWith("javax/") && !name.startsWith("javax/annotation/")
                && !name.startsWith("javax/vecmath/") || name.startsWith("jdk/") || name.startsWith("sun/")
                || name.startsWith("org/w3c/") || name.startsWith("org/xml/") || name.startsWith("com/sun/");
    }

    /** The class and everything above it, nearest first. Classes that cannot be found are left out. */
    public Iterable<ClassInfo> lineage(String name) {
        java.util.LinkedHashMap<String, ClassInfo> seen = new java.util.LinkedHashMap<>();
        // The chain of parent classes comes before any interface, as it does when Java looks a method up.
        Deque<String> interfaces = new ArrayDeque<>();
        for (ClassInfo c = get(name); c != null && !seen.containsKey(c.name); c = c.superName == null ? null : get(c.superName)) {
            seen.put(c.name, c);
            interfaces.addAll(c.interfaces);
        }
        while (!interfaces.isEmpty()) {
            String next = interfaces.poll();
            if (seen.containsKey(next)) continue;
            ClassInfo c = get(next);
            if (c == null) continue;
            seen.put(next, c);
            interfaces.addAll(c.interfaces);
        }
        return seen.values();
    }

    /** Whether everything above a class is known, so that "not found" really means it is not there. */
    public boolean isComplete(String name) {
        ClassInfo c = get(name);
        if (c == null) return false;
        for (ClassInfo part : lineage(name)) {
            for (String parent : part.parents()) {
                if (get(parent) == null) return false;
            }
        }
        return true;
    }

    /** The declaration a call would reach, or null. */
    public MemberInfo method(String owner, String name, String desc) {
        String wanted = name + desc;
        for (ClassInfo c : lineage(owner.startsWith("[") ? "java/lang/Object" : owner)) {
            MemberInfo found = c.methods.get(wanted);
            if (found != null) return found;
        }
        ClassInfo self = get(owner);
        // Interfaces have Object's methods without saying so.
        return self != null && self.isInterface() ? get("java/lang/Object").methods.get(wanted) : null;
    }

    /** The declaration a field access would reach, or null. */
    public MemberInfo field(String owner, String name, String desc) {
        for (ClassInfo c : lineage(owner)) {
            MemberInfo found = c.fields.get(name);
            if (found != null && found.desc.equals(desc)) return found;
        }
        return null;
    }

    /** Whether one class is the other or comes from it. */
    public boolean isKind(String name, String of) {
        if (name.equals(of) || of.equals("java/lang/Object")) return true;
        for (ClassInfo c : lineage(name)) {
            if (c.name.equals(of)) return true;
        }
        return false;
    }
}
