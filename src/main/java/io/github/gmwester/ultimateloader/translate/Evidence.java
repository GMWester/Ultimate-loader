package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.Added;
import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.JarSet;
import io.github.gmwester.ultimateloader.game.MemberInfo;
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
import org.objectweb.asm.Opcodes;

/** Finds out what a mod really uses. Many say they work with every later version, and few do. */
public final class Evidence {
    private static final Pattern ID = Pattern.compile("(?:class|method|field|comp)_\\d+");
    private static final Pattern SRG_ID = Pattern.compile("(?:[mf]_\\d+_|(?:func|field)_\\d+_[A-Za-z]+_?)");
    private static final int FIELD = 9;
    private static final int INTERFACE_METHOD = 11;
    private static final int NAME_AND_TYPE = 12;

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
        return missing(jar, host, exists, java.util.Collections.<String>emptySet());
    }

    /** @param open what the mod has opened by itself, as {@code owner.field} or {@code owner.method(desc)} */
    public static Set<String> missing(Path jar, GameIndex host, Predicate<String> exists, Set<String> open) {
        Set<String> missing = new TreeSet<>();
        try (JarSet mod = new JarSet(jar)) {
            GameIndex all = new GameIndex(mod, host.asSource()).with(Added.by(java.util.Collections.singletonList(jar), true));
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
                    MemberInfo found = tag == FIELD ? all.field(owner, member, desc) : all.method(owner, member, desc);
                    String what = member + (tag == FIELD ? "" : desc);
                    if (found == null || isClosed(found, name) && !open.contains(found.owner.name + "." + what)) missing.add(outside + "." + what);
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
        return ids(jar, ID);
    }

    /** Whether a text is nothing but the id of a method or field, as Fabric's or Forge's mods have them. */
    static boolean isId(String text) {
        return text.length() < 80 && text.indexOf('_') > 0 && !text.startsWith("class_") && (ID.matcher(text).matches() || SRG_ID.matcher(text).matches());
    }

    /** Forge's ids for methods and fields, which its mods used until 1.20.4. Later mods may still have some in texts, so only code counts. */
    public static Set<String> srgIds(Path jar) {
        final Set<String> ids = new HashSet<>();
        try (JarSet mod = new JarSet(jar)) {
            for (String name : mod.names()) {
                ClassReader reader = reader(mod, name);
                if (reader == null) continue;
                char[] buffer = new char[reader.getMaxStringLength()];
                for (int i = 1; i < reader.getItemCount(); i++) {
                    int at = reader.getItem(i);
                    if (at == 0 || reader.readByte(at - 1) != NAME_AND_TYPE) continue;
                    String member = reader.readUTF8(at, buffer);
                    if (SRG_ID.matcher(member).matches()) ids.add(member);
                }
                reader.accept(new org.objectweb.asm.ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                        if (SRG_ID.matcher(method).matches()) ids.add(method);
                        return null;
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        return ids;
    }

    private static Set<String> ids(Path jar, Pattern pattern) {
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
                    while (m.find()) ids.add(m.group());
                }
            }
        }
        return ids;
    }

    private static boolean isClosed(MemberInfo member, String from) {
        if (member.isPublic() || (member.access & Opcodes.ACC_PROTECTED) != 0 || !isGames(member.owner.name)) return false;
        String here = from.substring(0, from.lastIndexOf('/') + 1);
        return member.isPrivate() || !member.owner.name.startsWith(here) || member.owner.name.indexOf('/', here.length()) >= 0;
    }

    /** The parts of the game a mod opens for itself, going by its access widener or access transformer. */
    public static Set<String> opened(Path jar, io.github.gmwester.ultimateloader.mod.ModInfo mod) throws IOException {
        if (mod.accessRules == null) return java.util.Collections.emptySet();
        Map<String, byte[]> others = new HashMap<>();
        ModTranslator.read(jar, new HashMap<>(), others);
        byte[] rules = others.get(mod.accessRules);
        if (rules == null) return java.util.Collections.emptySet();
        String text = new String(rules, java.nio.charset.StandardCharsets.UTF_8);
        return mod.loader.isFabricLike() ? AccessRules.widener(text, new Unchanged()) : AccessRules.transformer(text, new Unchanged());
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
