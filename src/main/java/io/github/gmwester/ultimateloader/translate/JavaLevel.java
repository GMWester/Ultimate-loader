package io.github.gmwester.ultimateloader.translate;

import io.github.gmwester.ultimateloader.game.ClassInfo;
import io.github.gmwester.ultimateloader.game.GameIndex;
import io.github.gmwester.ultimateloader.runtime.OlderJava;
import io.github.gmwester.ultimateloader.util.Files2;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/** Makes classes for a newer Java run on the one the game has. That goes back to Java 17. Before that too much is different. */
final class JavaLevel {
    private static final int JAVA_17 = Opcodes.V17;
    private static final String HELPER = Type.getInternalName(OlderJava.class);

    /** The mod cannot run on this Java. */
    static final class TooOld extends ModTranslator.Unsuitable {
        private static final long serialVersionUID = 1;

        TooOld(int needed, int have) {
            super("It was made for Java " + (needed - 44) + ", and this game runs on Java " + (have - 44) + ". Choose Java " + Math.max(17, needed - 44)
                    + " for this instance to use it.");
        }
    }

    private final int host;
    private final GameIndex java;
    private final Map<String, String> helpers = new HashMap<>();

    /**
     * @param host the version of class files the running Java knows
     * @param java tells which methods that Java has
     */
    JavaLevel(int host, GameIndex java) {
        this.host = host;
        this.java = java;
        for (java.lang.reflect.Method method : OlderJava.class.getMethods()) {
            int dollar = method.getName().indexOf('$');
            if (dollar > 0) helpers.put(method.getName().substring(dollar + 1) + Type.getMethodDescriptor(method), method.getName());
        }
    }

    static int running() {
        return Integer.parseInt(System.getProperty("java.class.version").replaceAll("\\..*", ""));
    }

    /** @param home where helper classes of this mod go, ending in a slash */
    Map<String, byte[]> lower(Map<String, byte[]> classes, String home) throws IOException {
        int newest = 0;
        for (byte[] content : classes.values()) newest = Math.max(newest, version(content));
        if (newest <= host) return classes;
        if (host < JAVA_17) throw new TooOld(newest, host);
        Map<String, byte[]> result = new LinkedHashMap<>();
        Lowering lowering = new Lowering(home + "OlderJava");
        for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
            result.put(entry.getKey(), version(entry.getValue()) <= host ? entry.getValue() : lowering.lower(entry.getValue()));
        }
        if (lowering.used) result.put(home + "OlderJava", helper(home + "OlderJava"));
        return result;
    }

    private static int version(byte[] content) {
        return content.length < 8 ? 0 : (content[6] & 0xFF) << 8 | content[7] & 0xFF;
    }

    private static byte[] helper(String name) throws IOException {
        try (InputStream in = OlderJava.class.getResourceAsStream("OlderJava.class")) {
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(Files2.readAll(in)).accept(new ClassRemapper(writer, new Remapper(Opcodes.ASM9) {
                @Override
                public String map(String old) {
                    return old.equals(HELPER) ? name : old;
                }
            }), 0);
            return writer.toByteArray();
        }
    }

    private final class Lowering extends Remapper {
        private final String helper;
        private boolean used;

        Lowering(String helper) {
            super(Opcodes.ASM9);
            this.helper = helper;
        }

        @Override
        public String map(String name) {
            if (!name.startsWith("java/") || java.get(name) != null) return name;
            switch (name) {
                case "java/lang/MatchException": return "java/lang/IllegalStateException";
                case "java/util/SequencedCollection": return "java/util/Collection";
                case "java/util/SequencedSet": return "java/util/Set";
                case "java/util/SequencedMap": return "java/util/Map";
                default: return name;
            }
        }

        /** The name of the helper that stands in for a method this Java does not have, or null. */
        private String find(String owner, String name, String desc, boolean isStatic) {
            if (!owner.startsWith("java/") || java.get(owner) == null || java.method(owner, name, desc) != null) return null;
            for (ClassInfo above : java.lineage(owner)) {
                String full = isStatic ? desc : "(L" + above.name + ";" + desc.substring(1);
                String found = helpers.get(name + full);
                if (found == null) {
                    // They may return something more general.
                    for (Map.Entry<String, String> entry : helpers.entrySet()) {
                        if (entry.getKey().startsWith(name + full.substring(0, full.indexOf(')') + 1))) found = entry.getValue();
                    }
                }
                if (found != null && found.startsWith(above.name.substring(above.name.lastIndexOf('/') + 1) + "$")) return found;
            }
            return null;
        }

        private String descOf(String found, String name, String owner, String desc, boolean isStatic) {
            String type = found.substring(0, found.indexOf('$'));
            for (Map.Entry<String, String> entry : helpers.entrySet()) {
                if (!entry.getValue().equals(found)) continue;
                String full = entry.getKey().substring(name.length());
                Type[] takes = Type.getArgumentTypes(full);
                Type[] given = Type.getArgumentTypes(desc);
                int skip = isStatic ? 0 : 1;
                boolean same = takes.length == given.length + skip && (isStatic || takes[0].getInternalName().endsWith("/" + type));
                for (int i = 0; same && i < given.length; i++) same = takes[i + skip].equals(given[i]);
                if (same) return full;
            }
            throw new IllegalStateException(found + desc + owner);
        }

        byte[] lower(byte[] content) {
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(content).accept(new ClassRemapper(writer, this) {
                @Override
                public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                    super.visit(host, access, name, signature, superName, interfaces);
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                    return new Body(super.visitMethod(access, name, desc, signature, exceptions));
                }
            }, 0);
            return writer.toByteArray();
        }

        /** Sits in front of the renaming, so it sees everything as the mod wrote it. */
        private final class Body extends MethodVisitor {
            Body(MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                boolean isStatic = opcode == Opcodes.INVOKESTATIC;
                String there = opcode == Opcodes.INVOKESPECIAL ? null : find(map(owner), name, desc, isStatic);
                if (there == null) {
                    super.visitMethodInsn(opcode, owner, name, desc, itf);
                    return;
                }
                used = true;
                String full = descOf(there, name, owner, desc, isStatic);
                super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, there, full, false);
                Type wanted = Type.getReturnType(desc);
                if (!wanted.equals(Type.getReturnType(full))) super.visitTypeInsn(Opcodes.CHECKCAST, wanted.getInternalName());
            }

            @Override
            public void visitInvokeDynamicInsn(String name, String desc, Handle bootstrap, Object... arguments) {
                Handle by = bootstrap;
                if (by.getOwner().equals("java/lang/runtime/SwitchBootstraps") && java.get(by.getOwner()) == null) {
                    used = true;
                    by = new Handle(Opcodes.H_INVOKESTATIC, helper, by.getName(), by.getDesc(), false);
                }
                Object[] now = arguments.clone();
                for (int i = 0; i < now.length; i++) {
                    if (!(now[i] instanceof Handle)) continue;
                    Handle handle = (Handle) now[i];
                    if (handle.getTag() < Opcodes.H_INVOKEVIRTUAL || handle.getTag() == Opcodes.H_NEWINVOKESPECIAL || handle.getTag() == Opcodes.H_INVOKESPECIAL) continue;
                    boolean isStatic = handle.getTag() == Opcodes.H_INVOKESTATIC;
                    String there = find(map(handle.getOwner()), handle.getName(), handle.getDesc(), isStatic);
                    if (there == null) continue;
                    used = true;
                    now[i] = new Handle(Opcodes.H_INVOKESTATIC, helper, there, descOf(there, handle.getName(), handle.getOwner(), handle.getDesc(), isStatic), false);
                }
                super.visitInvokeDynamicInsn(name, desc, by, now);
            }
        }
    }
}
