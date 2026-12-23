package io.github.gmwester.ultimateloader.agent;

import io.github.gmwester.ultimateloader.util.Files2;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Since 26.4 the game describes its commands to players, and stops when a part of one is of a kind it cannot describe. Those of older
 * mods are any code at all, so they are described as the closest thing the game knows. What a command really takes, and who may use it,
 * is still checked by the mod's own parts when someone uses it.
 */
final class OlderCommands implements ClassFileTransformer {
    private static final String CONDITION = "net/minecraft/server/permissions/PermissionProviderCheck";
    private static final String PARTS = "/io/github/gmwester/ultimateloader/shim-files/io/github/gmwester/ultimateloader/shims/CommandParts.class.bin";

    /** Class to the method that refuses what it does not know. */
    private final Map<String, String> places = new HashMap<>();

    OlderCommands() {
        places.put("net/minecraft/commands/CommandBox", "convertNodePermissionCheck");
        places.put("net/minecraft/commands/arguments/SerializableArgument", "castOrThrow");
        places.put("net/minecraft/commands/suggestions/CustomSuggestion", "castOrThrow");
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] content) {
        String place = name == null ? null : places.get(name);
        if (place == null) return null;
        try {
            ClassNode node = new ClassNode();
            new ClassReader(content).accept(node, 0);
            MethodNode refuses = null;
            for (MethodNode method : node.methods) {
                if (method.name.equals(place) && (method.access & Opcodes.ACC_STATIC) != 0 && Type.getArgumentTypes(method.desc).length == 1) refuses = method;
            }
            if (refuses == null) return null;
            String part = name.endsWith("Argument") ? "argument" : name.endsWith("Suggestion") ? "suggestion" : null;
            if (part != null) node.methods.add(part(part));
            for (AbstractInsnNode insn : refuses.instructions.toArray()) {
                if (insn.getOpcode() != Opcodes.ATHROW) continue;
                refuses.instructions.insertBefore(insn, new InsnNode(Opcodes.POP));
                if (part == null) {
                    refuses.instructions.insertBefore(insn, new FieldInsnNode(Opcodes.GETSTATIC, CONDITION, "ALWAYS_PASS", "L" + CONDITION + ";"));
                } else {
                    MethodNode added = node.methods.get(node.methods.size() - 1);
                    refuses.instructions.insertBefore(insn, new VarInsnNode(Opcodes.ALOAD, 0));
                    refuses.instructions.insertBefore(insn, new MethodInsnNode(Opcodes.INVOKESTATIC, name, added.name, added.desc, (node.access & Opcodes.ACC_INTERFACE) != 0));
                }
                refuses.instructions.set(insn, new InsnNode(Opcodes.ARETURN));
            }
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** One of the prepared methods, for use inside another class. */
    private static MethodNode part(String name) throws IOException {
        try (InputStream in = OlderCommands.class.getResourceAsStream(PARTS)) {
            ClassNode parts = new ClassNode();
            new ClassReader(Files2.readAll(in)).accept(parts, ClassReader.SKIP_DEBUG);
            for (MethodNode method : parts.methods) {
                if (!method.name.equals(name)) continue;
                method.name = "ultimateloader$" + name;
                method.access = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;
                return method;
            }
        }
        throw new IOException(name);
    }
}
