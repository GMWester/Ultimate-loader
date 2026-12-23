package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Universe;
import io.github.gmwester.ultimateloader.names.Namespace;
import io.github.gmwester.ultimateloader.net.Fetcher;
import io.github.gmwester.ultimateloader.net.GameFiles;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.objectweb.asm.Opcodes;

/**
 * For writing rules: proposes what the classes and methods of a loader's API are called in another version. A person has to look at the result.
 * Arguments: a folder for downloads, loader:version twice, and the start of the package names to compare.
 */
public final class ApiDiff {
    public static void main(String[] args) throws Exception {
        Fetcher fetcher = new Fetcher(Paths.get(args[0]));
        Universe universe = new Universe(new GameFiles(fetcher));
        RuleCheck.Game old = new RuleCheck.Game(universe, fetcher, args[1], new ArrayList<Path>());
        RuleCheck.Game now = new RuleCheck.Game(universe, fetcher, args[2], new ArrayList<Path>());
        NameMap games = universe.between(Namespace.MOJANG, old.version, Namespace.MOJANG, now.version);
        Map<String, ClassInfo> before = api(old, args[3]);
        Map<String, ClassInfo> after = api(now, args[3]);
        Map<String, String> found = new HashMap<>();
        for (int round = 0; round < 3; round++) {
            for (String name : before.keySet()) {
                if (after.containsKey(name)) {
                    found.put(name, name);
                    continue;
                }
                String best = null;
                double most = 0.35;
                for (String candidate : after.keySet()) {
                    if (before.containsKey(candidate)) continue;
                    double score = alike(before.get(name), after.get(candidate), games, found);
                    if (score > most) {
                        most = score;
                        best = candidate;
                    }
                }
                if (best != null) found.put(name, best);
                if (round == 2) System.out.println(best == null ? "?     class " + name : String.format("%.2f  class %s -> %s", most, name, best));
            }
        }
        for (String name : before.keySet()) {
            ClassInfo was = before.get(name);
            ClassInfo is = found.get(name) == null ? null : after.get(found.get(name));
            if (is == null) continue;
            for (boolean fields : new boolean[] {false, true}) {
                Set<String> left = new TreeSet<>();
                for (MemberInfo member : (fields ? is.fields : is.methods).values()) {
                    if (visible(member)) left.add(member.name + (fields ? ":" : "") + member.desc);
                }
                List<MemberInfo> lost = new ArrayList<>();
                for (MemberInfo member : (fields ? was.fields : was.methods).values()) {
                    if (visible(member) && !left.remove(member.name + (fields ? ":" : "") + map(member.desc, games, found))) lost.add(member);
                }
                for (MemberInfo member : lost) {
                    String desc = map(member.desc, games, found);
                    List<String> all = new ArrayList<>();
                    for (String one : left) {
                        if (one.endsWith((fields ? ":" : "") + desc) && (fields || one.indexOf('(') == one.length() - desc.length())) all.add(one);
                    }
                    if (all.isEmpty()) {
                        for (String one : left) {
                            if (one.startsWith(member.name + (fields ? ":" : "("))) all.add(one);
                        }
                    }
                    System.out.println("  " + was.name + "." + member.name + (fields ? ":" : "") + member.desc + "  ->  " + (all.isEmpty() ? "?" : String.join(" | ", all)));
                }
            }
        }
    }

    private static boolean visible(MemberInfo member) {
        return (member.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0 && (member.access & Opcodes.ACC_SYNTHETIC) == 0 && !member.name.contains("$");
    }

    private static Map<String, ClassInfo> api(RuleCheck.Game game, String start) {
        Map<String, ClassInfo> all = new TreeMap<>();
        for (String name : game.index.asSource().names()) {
            if (!name.startsWith(start) || name.contains("/impl/") || name.contains("/mixin/") || name.contains("/test")) continue;
            ClassInfo info = game.index.get(name);
            if (info != null && (info.access & Opcodes.ACC_PUBLIC) != 0 && (info.access & Opcodes.ACC_SYNTHETIC) == 0) all.put(name, info);
        }
        return all;
    }

    private static String map(String desc, NameMap games, Map<String, String> found) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < desc.length(); i++) {
            int end = desc.charAt(i) == 'L' ? desc.indexOf(';', i) : i;
            if (end == i) {
                out.append(desc.charAt(i));
                continue;
            }
            String name = desc.substring(i + 1, end);
            String there = found.containsKey(name) ? found.get(name) : name.startsWith("net/fabricmc/") ? name : games.cls(name);
            out.append('L').append(there == null ? name : there).append(';');
            i = end;
        }
        return out.toString();
    }

    private static double alike(ClassInfo was, ClassInfo is, NameMap games, Map<String, String> found) {
        List<String> a = new ArrayList<>();
        List<String> b = new ArrayList<>();
        for (MemberInfo m : was.methods.values()) if (visible(m)) a.addAll(Arrays.asList(m.name, map(m.desc, games, found)));
        for (MemberInfo m : was.fields.values()) if (visible(m)) a.addAll(Arrays.asList(m.name, map(m.desc, games, found)));
        for (MemberInfo m : is.methods.values()) if (visible(m)) b.addAll(Arrays.asList(m.name, m.desc));
        for (MemberInfo m : is.fields.values()) if (visible(m)) b.addAll(Arrays.asList(m.name, m.desc));
        int shared = 0;
        List<String> rest = new ArrayList<>(b);
        for (String one : a) if (rest.remove(one)) shared++;
        double members = a.isEmpty() && b.isEmpty() ? 0.5 : 2.0 * shared / (a.size() + b.size());
        Set<String> words = words(was.name);
        Set<String> others = words(is.name);
        Set<String> both = new HashSet<>(words);
        both.retainAll(others);
        double name = 2.0 * both.size() / (words.size() + others.size());
        String home = was.name.substring(0, was.name.lastIndexOf('/'));
        boolean outer = was.name.contains("$") && is.name.contains("$") && is.name.substring(0, is.name.lastIndexOf('$')).equals(found.get(was.name.substring(0, was.name.lastIndexOf('$'))));
        if (was.name.contains("$") != is.name.contains("$")) return 0;
        return members * 0.55 + name * 0.3 + (is.name.startsWith(home + "/") || outer ? 0.15 : 0);
    }

    private static Set<String> words(String name) {
        Set<String> words = new HashSet<>();
        for (String word : name.substring(name.lastIndexOf('/') + 1).split("(?<=[a-z])(?=[A-Z])|\\$")) words.add(word.toLowerCase(java.util.Locale.ROOT));
        return words;
    }
}
