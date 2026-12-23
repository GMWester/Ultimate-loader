package io.github.gmwester.ultimateloader.link;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.Type;

/**
 * From one version to another where both carry Mojang's real names. Most things kept theirs. A class
 * that did not is looked for under its short name elsewhere, then by what it contains.
 */
public final class AcrossNames extends NameMap {
    private static final double ALIKE = 0.6;
    private static final int ENOUGH_MEMBERS = 3;

    private final Set<String> fromNames;
    private final GameIndex from;
    private final Set<String> toNames;
    private final GameIndex to;
    private final Map<String, String> found = new HashMap<>();
    /** Classes only the newer game has, by short name and by package. */
    private final Map<String, List<String>> addedByShortName = new HashMap<>();
    private final Map<String, List<String>> addedByPackage = new HashMap<>();

    public AcrossNames(Set<String> fromNames, GameIndex from, Set<String> toNames, GameIndex to) {
        this.fromNames = fromNames;
        this.from = from;
        this.toNames = toNames;
        this.to = to;
        for (String name : toNames) {
            if (fromNames.contains(name)) continue;
            addedByShortName.computeIfAbsent(shortName(name), k -> new ArrayList<>()).add(name);
            addedByPackage.computeIfAbsent(packageOf(name), k -> new ArrayList<>()).add(name);
        }
    }

    private static String shortName(String name) {
        return name.substring(name.lastIndexOf('/') + 1);
    }

    private static String packageOf(String name) {
        return name.substring(0, name.lastIndexOf('/') + 1);
    }

    @Override
    public synchronized String cls(String name) {
        if (toNames.contains(name) || !fromNames.contains(name)) return name;
        if (!found.containsKey(name)) found.put(name, search(name));
        return found.get(name);
    }

    private String search(String name) {
        int nested = name.lastIndexOf('$');
        if (nested > 0) {
            String outer = cls(name.substring(0, nested));
            if (outer != null && toNames.contains(outer + name.substring(nested))) return outer + name.substring(nested);
        }
        List<String> moved = addedByShortName.get(shortName(name));
        if (moved != null) return moved.size() == 1 ? moved.get(0) : mostAlike(name, moved, 0);
        List<String> neighbours = addedByPackage.get(packageOf(name));
        return neighbours == null ? null : mostAlike(name, neighbours, ALIKE);
    }

    private String mostAlike(String name, List<String> candidates, double atLeast) {
        Set<String> wanted = members(from.get(name));
        if (atLeast > 0 && wanted.size() < ENOUGH_MEMBERS) return null;
        String best = null;
        double bestScore = atLeast;
        for (String candidate : candidates) {
            Set<String> has = members(to.get(candidate));
            Set<String> shared = new HashSet<>(has);
            shared.retainAll(wanted);
            double all = has.size() + wanted.size() - shared.size();
            double score = all == 0 ? 0 : shared.size() / all;
            if (best == null ? score >= bestScore : score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    private static Set<String> members(ClassInfo info) {
        Set<String> names = new HashSet<>();
        if (info == null) return names;
        for (MemberInfo method : info.methods.values()) {
            if (method.name.charAt(0) != '<' && !method.name.contains("$")) names.add(method.name + "()");
        }
        names.addAll(info.fields.keySet());
        return names;
    }

    @Override
    public Target method(String owner, String name, String desc) {
        String there = cls(owner);
        if (there == null) return null;
        String wanted = desc(desc);
        MemberInfo same = to.method(there, name, wanted);
        if (same != null) return new Target(same.owner.name, name, same.desc);
        if (!fromNames.contains(owner)) return new Target(there, name, wanted);
        // The same name in another shape. It has to be clear which one is meant.
        MemberInfo best = null;
        int bestScore = Integer.MIN_VALUE;
        boolean tie = false;
        for (ClassInfo above : to.lineage(there)) {
            for (MemberInfo candidate : above.methodsNamed(name)) {
                if (from.method(owner, name, candidate.desc) != null) continue; // that one existed before, so it is another
                int score = likeness(wanted, candidate.desc);
                if (score > bestScore) {
                    best = candidate;
                    bestScore = score;
                    tie = false;
                } else if (score == bestScore && !candidate.desc.equals(best.desc)) {
                    tie = true;
                }
            }
            if (name.equals("<init>")) break;
        }
        return best == null || tie ? null : new Target(best.owner.name, name, best.desc);
    }

    /** How many arguments, counted from the front and then the back, two shapes have in common. */
    private static int likeness(String one, String other) {
        Type[] a = Type.getArgumentTypes(one);
        Type[] b = Type.getArgumentTypes(other);
        int front = 0;
        while (front < a.length && front < b.length && a[front].equals(b[front])) front++;
        int back = 0;
        while (back < a.length - front && back < b.length - front && a[a.length - 1 - back].equals(b[b.length - 1 - back])) back++;
        int alike = (front + back) * 4 + (Type.getReturnType(one).equals(Type.getReturnType(other)) ? 1 : 0) + (a.length == b.length ? 2 : 0);
        return alike * 8 - Math.min(7, Math.abs(a.length - b.length)); // among those that are just as close, the one that changed least
    }

    @Override
    public Target field(String owner, String name, String desc) {
        String there = cls(owner);
        if (there == null) return null;
        for (ClassInfo above : to.lineage(there)) {
            MemberInfo field = above.fields.get(name);
            if (field != null) return new Target(above.name, name, field.desc);
        }
        return fromNames.contains(owner) ? null : new Target(there, name, desc(desc));
    }
}
