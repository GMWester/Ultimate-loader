package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Target;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.objectweb.asm.ClassReader;

/** Finds out what a mod really uses. Many say they work with every later version, and few do. */
public final class Evidence {
    private static final Pattern ID = Pattern.compile("(?:class|method|field|comp)_\\d+");
    private static final Pattern SRG_ID = Pattern.compile("(?:[mf]_\\d+_|(?:func|field)_\\d+_[A-Za-z]+_?)");
    private static final int FIELD = 9;
    private static final int INTERFACE_METHOD = 11;

    private Evidence() {}

    /** Parts of the game the mod uses and the host's game does not have. */
    public static Set<String> missing(Path jar, GameIndex host) {
        return missing(jar, host, name -> true);
    }

    /**
     * @param exists whether the host's version has a class at all, on whichever side. One that only the
     *     other side has is no sign of a wrong version.
     */
    public static Set<String> missing(Path jar, GameIndex host, Predicate<String> exists) {
        Set<String> missing = new TreeSet<>();
        try (JarSet mod = new JarSet(jar)) {
            GameIndex all = new GameIndex(mod, host.asSource());
            for (String name : mod.names()) {
                ClassReader reader = reader(mod, name);
                if (reader == null) continue;
                char[] buffer = new char[reader.getMaxStringLength()];
                for (int i = 1; i < reader.getItemCount(); i++) {
                    int at = reader.getItem(i);
                    int tag = at == 0 ? 0 : reader.readByte(at - 1);
                    if (tag < FIELD || tag > INTERFACE_METHOD) continue;
                    String owner = reader.readClass(at, buffer);
                    int nameAndType = reader.getItem(reader.readUnsignedShort(at + 2));
                    String member = reader.readUTF8(nameAndType, buffer);
                    String desc = reader.readUTF8(nameAndType + 2, buffer);
                    String outside = owner;
                    while (outside != null && mod.names().contains(outside)) {
                        ClassInfo info = all.get(outside);
                        outside = info == null ? null : info.superName;
                    }
                    if (outside == null || !isGames(outside)) continue;
                    if (host.get(outside) == null) {
                        if (!exists.test(outside)) missing.add(outside);
                        continue;
                    }
                    if (!all.isComplete(owner)) continue;
                    if ((tag == FIELD ? all.field(owner, member, desc) : all.method(owner, member, desc)) == null) {
                        missing.add(outside + "." + member + (tag == FIELD ? "" : desc));
                    }
                }
            }
        }
        return missing;
    }

    /** Whether every change a mod makes to the game finds its place in the host's game, exactly as written. */
    public static boolean mixinsFit(Path jar, Collection<String> configs, GameIndex host) throws IOException {
        if (configs.isEmpty()) return true;
        Map<String, byte[]> classes = new HashMap<>();
        Map<String, byte[]> others = new HashMap<>();
        ModTranslator.read(jar, classes, others);
        Notes notes = new Notes();
        MixinRewriter rewriter = new MixinRewriter("", new Unchanged(), null, host, notes);
        rewriter.rewrite(configs, classes, others);
        return notes.count(Notes.Kind.MIXIN) == 0 && !rewriter.adapted();
    }

    /** For a mod that is supposed to fit already. */
    private static final class Unchanged extends NameMap {
        @Override
        public String cls(String name) {
            return name;
        }

        @Override
        public Target method(String owner, String name, String desc) {
            return new Target(owner, name, desc);
        }

        @Override
        public Target field(String owner, String name, String desc) {
            return new Target(owner, name, desc);
        }
    }

    /** Fabric's ids for everything of the game that the mod mentions. */
    public static Set<String> ids(Path jar) {
        return ids(jar, ID, false);
    }

    /** Forge's ids for methods and fields, which its mods used until 1.20.4. */
    public static Set<String> srgIds(Path jar) {
        return ids(jar, SRG_ID, true);
    }

    private static Set<String> ids(Path jar, Pattern pattern, boolean whole) {
        Set<String> ids = new HashSet<>();
        try (JarSet mod = new JarSet(jar)) {
            for (String name : mod.names()) {
                ClassReader reader = reader(mod, name);
                if (reader == null) continue;
                char[] buffer = new char[reader.getMaxStringLength()];
                for (int i = 1; i < reader.getItemCount(); i++) {
                    int at = reader.getItem(i);
                    if (at == 0 || reader.readByte(at - 1) != 1) continue;
                    // The text itself starts after its tag and length.
                    Matcher m = pattern.matcher(utf8(reader, at));
                    if (whole ? m.matches() : m.find()) {
                        do ids.add(m.group());
                        while (!whole && m.find());
                    }
                }
            }
        }
        return ids;
    }

    private static String utf8(ClassReader reader, int at) {
        int length = reader.readUnsignedShort(at);
        StringBuilder text = new StringBuilder(length);
        for (int i = 0; i < length; i++) text.append((char) (reader.readByte(at + 2 + i) & 0xFF));
        return text.toString();
    }

    private static ClassReader reader(JarSet mod, String name) {
        try {
            return new ClassReader(mod.find(name));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean isGames(String name) {
        return name.startsWith("net/minecraft/") || name.startsWith("com/mojang/blaze3d/") || name.startsWith("com/mojang/math/");
    }
}
