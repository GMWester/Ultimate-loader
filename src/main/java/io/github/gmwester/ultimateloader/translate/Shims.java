package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.ClassSource;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.game.MemberInfo;
import io.github.gmwester.ultimateloader.link.NameMap;
import io.github.gmwester.ultimateloader.link.Target;
import io.github.gmwester.ultimateloader.util.Files2;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Helpers written by hand for things that changed too much for a rule in one line. They are kept under
 * Mojang's names, used only where the host has everything they call, and copied into the mods that need them.
 */
final class Shims implements ClassSource {
    static final String PLACE = "io/github/gmwester/ultimateloader/shims/";
    /** Classes that were given another name, and nothing else. */
    static final Map<String, String> ALIASES = new HashMap<>();

    static {
        ALIASES.put("ResourceLocation", "Identifier");
        ALIASES.put("Identifier", "ResourceLocation");
    }

    private final Map<String, byte[]> classes;
    private final Map<String, ClassNode> nodes = new HashMap<>();

    Shims(Map<String, byte[]> classes) {
        this.classes = classes;
    }

    /** Those inside this loader. */
    static Shims shipped() {
        Map<String, byte[]> classes = new HashMap<>();
        String folder = "/io/github/gmwester/ultimateloader/shim-files/";
        try {
            for (String name : new String(read(folder + "list.txt"), StandardCharsets.UTF_8).split("\\R")) {
                if (!name.isEmpty()) classes.put(name, read(folder + name + ".class.bin"));
            }
        } catch (IOException | NullPointerException e) {
            throw new IllegalStateException("The loader file is damaged: helpers", e);
        }
        return new Shims(classes);
    }

    private static byte[] read(String path) throws IOException {
        try (InputStream in = Shims.class.getResourceAsStream(path)) {
            return Files2.readAll(in);
        }
    }

    @Override
    public byte[] find(String name) {
        return classes.get(name);
    }

    @Override
    public Set<String> names() {
        return classes.keySet();
    }

    private ClassNode node(String name) {
        return nodes.computeIfAbsent(name, n -> {
            ClassNode node = new ClassNode();
            new ClassReader(classes.get(n)).accept(node, 0);
            return node;
        });
    }

    /** What one version of the game has decides which helpers can be used there. */
    final class On {
        private final GameIndex now;
        private final NameMap toHost;
        private final Map<String, Boolean> known = new HashMap<>();
        private final Map<String, String> names = new HashMap<>();
        /** The last thing that a helper needed and was not there. For whoever writes one. */
        String lacked;

        /**
         * @param now the host's game under Mojang's names, and these helpers
         * @param toHost from there to the names the host runs with
         */
        On(GameIndex now, NameMap toHost) {
            this.now = now;
            this.toHost = toHost;
        }

        /**
         * What a class of the game is called in this version. Some were only renamed or moved to another package,
         * and the helpers are written with one of the names.
         */
        private String real(String name) {
            if (name.charAt(0) == '[') return name.endsWith(";") ? name.substring(0, name.indexOf('L') + 1) + real(name.substring(name.indexOf('L') + 1, name.length() - 1)) + ";" : name;
            if (name.startsWith(PLACE) || !name.startsWith("net/minecraft/") && !name.startsWith("com/mojang/")) return name;
            return names.computeIfAbsent(name, n -> {
                if (now.get(n) != null) return n;
                String there = find(n.substring(n.lastIndexOf('/') + 1));
                if (there == null) there = find(ALIASES.getOrDefault(n.substring(n.lastIndexOf('/') + 1), ""));
                return there == null ? n : there;
            });
        }

        private String find(String name) {
            String found = null;
            for (String full : name.isEmpty() ? Collections.<String>emptySet() : now.asSource().names()) {
                if (!full.endsWith("/" + name) || full.startsWith(PLACE)) continue;
                if (found != null) return null;
                found = full;
            }
            return found;
        }

        String realDesc(String desc) {
            if (desc.indexOf('L') < 0) return desc;
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < desc.length(); i++) {
                if (desc.charAt(i) != 'L') {
                    out.append(desc.charAt(i));
                    continue;
                }
                int end = desc.indexOf(';', i);
                out.append('L').append(real(desc.substring(i + 1, end))).append(';');
                i = end;
            }
            return out.toString();
        }

        /** Whether everything a method needs is there. */
        boolean works(String owner, String name, String desc) {
            String key = owner + "." + name + desc;
            Boolean before = known.get(key);
            if (before != null) return before;
            known.put(key, true); // methods may call each other in a circle
            boolean works = false;
            for (MethodNode method : node(owner).methods) {
                if (method.name.equals(name) && method.desc.equals(desc)) works = has(method);
            }
            known.put(key, works);
            return works;
        }

        boolean has(String owner, String name) {
            for (MethodNode method : node(owner).methods) {
                if (method.name.equals(name)) return true;
            }
            return false;
        }

        private boolean has(MethodNode method) {
            for (Type type : Type.getArgumentTypes(method.desc)) {
                if (!has(type)) return false;
            }
            if (!has(Type.getReturnType(method.desc))) return false;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode && !has(Type.getObjectType(((TypeInsnNode) insn).desc))) return false;
                if (insn instanceof FieldInsnNode) {
                    FieldInsnNode f = (FieldInsnNode) insn;
                    if (!has(f.owner, f.name, f.desc, f.getOpcode() == Opcodes.GETSTATIC || f.getOpcode() == Opcodes.PUTSTATIC)) return false;
                }
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode m = (MethodInsnNode) insn;
                    if (!has(m.owner, m.name, m.desc, m.getOpcode() == Opcodes.INVOKESTATIC)) return false;
                }
                if (insn instanceof InvokeDynamicInsnNode) {
                    for (Object argument : ((InvokeDynamicInsnNode) insn).bsmArgs) {
                        if (!(argument instanceof Handle)) continue;
                        Handle h = (Handle) argument;
                        if (!has(h.getOwner(), h.getName(), h.getDesc(), h.getTag() == Opcodes.H_INVOKESTATIC)) return false;
                    }
                }
            }
            return true;
        }

        private boolean has(Type type) {
            while (type.getSort() == Type.ARRAY) type = type.getElementType();
            boolean there = type.getSort() != Type.OBJECT || GameIndex.isJavas(type.getInternalName()) || now.get(real(type.getInternalName())) != null;
            if (!there) lacked = type.getInternalName();
            return there;
        }

        private boolean has(String owner, String name, String desc, boolean isStatic) {
            if (owner.charAt(0) == '[' || GameIndex.isJavas(owner)) return true;
            if (owner.startsWith(PLACE)) {
                if (!desc.startsWith("(") || !classes.containsKey(owner)) return true;
                for (MethodNode method : node(owner).methods) {
                    if (method.name.equals(name) && method.desc.equals(desc)) return works(owner, name, desc);
                }
                return inherited(owner, name, realDesc(desc)) != null;
            }
            String realOwner = real(owner);
            String realDesc = realDesc(desc);
            MemberInfo member = now.get(realOwner) == null ? null : desc.startsWith("(") ? now.method(realOwner, name, realDesc) : now.field(realOwner, name, realDesc);
            boolean there = member != null && member.desc.equals(realDesc) && member.isStatic() == isStatic;
            if (!there) lacked = owner + "." + name + desc;
            return there;
        }

        /** The method of the game that a helper's own class has from its parents, or takes the place of. */
        private MemberInfo inherited(String owner, String name, String desc) {
            for (ClassInfo above : now.lineage(owner)) {
                MemberInfo method = above.name.startsWith(PLACE) ? null : above.methods.get(name + desc);
                if (method != null) return method;
            }
            return null;
        }

        /** The class as others will see it once it is in place. */
        ClassInfo outline(String name, String place) {
            return ClassInfo.read(write(name, place, new HashSet<String>()));
        }

        /**
         * @param place the package it goes to, ending in a slash
         * @param open collects parts of the game it needs opened
         */
        byte[] write(String name, String place, Set<String> open) {
            ClassNode whole = new ClassNode();
            new ClassReader(classes.get(name)).accept(whole, 0);
            for (MethodNode method : whole.methods) {
                if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                if (works(name, method.name, method.desc)) {
                    findClosed(method, open);
                    continue;
                }
                // Another version's business. Nobody calls it here, but Java would still look at it.
                method.instructions.clear();
                method.tryCatchBlocks.clear();
                method.localVariables = null;
                method.visitInsn(Opcodes.ACONST_NULL);
                method.visitInsn(Opcodes.ATHROW);
                method.maxStack = 1;
            }
            whole.methods.removeIf(method -> !method.name.startsWith("<") && !works(name, method.name, method.desc) && (method.access & Opcodes.ACC_ABSTRACT) == 0);
            ClassWriter writer = new ClassWriter(0);
            whole.accept(new ClassRemapper(writer, new Remapper(Opcodes.ASM9) {
                @Override
                public String map(String old) {
                    if (old.startsWith(PLACE)) return place + old.substring(PLACE.length());
                    String real = real(old);
                    String there = toHost.cls(real);
                    return there == null ? real : there;
                }

                @Override
                public String mapMethodName(String owner, String method, String desc) {
                    if (owner.charAt(0) == '[' || GameIndex.isJavas(owner) || method.startsWith("<")) return method;
                    String realOwner = real(owner);
                    String realDesc = realDesc(desc);
                    MemberInfo declared = owner.startsWith(PLACE) ? inherited(owner, method, realDesc) : now.method(realOwner, method, realDesc);
                    if (declared == null && owner.startsWith(PLACE)) return method;
                    Target there = toHost.method(declared == null ? realOwner : declared.owner.name, method, realDesc);
                    return there == null ? method : there.name;
                }

                /** The method of the interface that a lambda is written for. */
                @Override
                public String mapInvokeDynamicMethodName(String method, String desc, Handle bootstrap, Object... arguments) {
                    String itf = Type.getReturnType(desc).getInternalName();
                    ClassInfo info = itf.startsWith(PLACE) || GameIndex.isJavas(itf) ? null : now.get(real(itf));
                    if (info == null) return method;
                    String written = arguments.length > 0 && arguments[0] instanceof Type ? realDesc(((Type) arguments[0]).getDescriptor()) : "";
                    MemberInfo declared = now.method(info.name, method, written);
                    Target there = declared == null ? null : toHost.method(declared.owner.name, method, written);
                    return there == null ? method : there.name;
                }

                @Override
                public String mapFieldName(String owner, String field, String desc) {
                    if (owner.startsWith(PLACE) || GameIndex.isJavas(owner)) return field;
                    String realOwner = real(owner);
                    String realDesc = realDesc(desc);
                    MemberInfo declared = now.field(realOwner, field, realDesc);
                    Target there = toHost.field(declared == null ? realOwner : declared.owner.name, field, realDesc);
                    return there == null ? field : there.name;
                }
            }));
            return writer.toByteArray();
        }

        private void findClosed(MethodNode method, Set<String> open) {
            for (AbstractInsnNode insn : method.instructions) {
                MemberInfo member = null;
                if (insn instanceof FieldInsnNode && !((FieldInsnNode) insn).owner.startsWith(PLACE)) {
                    FieldInsnNode f = (FieldInsnNode) insn;
                    member = now.field(real(f.owner), f.name, realDesc(f.desc));
                    boolean writes = f.getOpcode() == Opcodes.PUTFIELD || f.getOpcode() == Opcodes.PUTSTATIC;
                    if (member != null && member.isPublic() && !(writes && member.isFinal())) member = null;
                } else if (insn instanceof MethodInsnNode && !((MethodInsnNode) insn).owner.startsWith(PLACE)) {
                    MethodInsnNode m = (MethodInsnNode) insn;
                    member = m.owner.charAt(0) == '[' ? null : now.method(real(m.owner), m.name, realDesc(m.desc));
                    if (member != null && member.isPublic()) member = null;
                }
                if (member == null || GameIndex.isJavas(member.owner.name)) continue;
                Target there = member.desc.startsWith("(") ? toHost.method(member.owner.name, member.name, member.desc) : toHost.field(member.owner.name, member.name, member.desc);
                if (there != null) open.add(there.owner + "." + there.name + (member.desc.startsWith("(") ? there.desc : ""));
            }
        }

        /** Every helper a helper needs, itself included. */
        void addNeeded(String name, Set<String> all) {
            if (!classes.containsKey(name) || !all.add(name)) return;
            new ClassReader(classes.get(name)).accept(new ClassRemapper(new ClassNode(), new Remapper(Opcodes.ASM9) {
                @Override
                public String map(String other) {
                    if (other.startsWith(PLACE)) addNeeded(other, all);
                    return other;
                }
            }), 0);
        }
    }
}
