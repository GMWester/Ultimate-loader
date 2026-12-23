package io.github.gmwester.ultimateloader.agent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Makes parts of the game reachable that translated mods need and that are closed in this version.
 * Every loader has its own file format for this. Doing it as classes load works under all of them.
 */
public final class AccessOpener implements ClassFileTransformer {
    /** Class to the members to open in it. */
    private final Map<String, Set<String>> wanted = new HashMap<>();
    private final Set<String> classes = new HashSet<>();

    /** @param open entries such as {@code a/B}, {@code a/B.field} and {@code a/B.method(I)V} */
    public AccessOpener(Set<String> open) {
        for (String entry : open) {
            int parenthesis = entry.indexOf('(');
            int dot = entry.lastIndexOf('.', parenthesis < 0 ? entry.length() : parenthesis);
            if (dot < 0) {
                classes.add(entry);
                wanted.computeIfAbsent(entry, k -> new HashSet<>());
            } else {
                wanted.computeIfAbsent(entry.substring(0, dot), k -> new HashSet<>()).add(entry.substring(dot + 1));
            }
            // A nested class keeps a second copy of its access in the class around it.
            String owner = dot < 0 ? entry : entry.substring(0, dot);
            int nested = owner.lastIndexOf('$');
            if (dot < 0 && nested > 0) wanted.computeIfAbsent(owner.substring(0, nested), k -> new HashSet<>());
        }
    }

    @Override
    public byte[] transform(ClassLoader loader, final String name, Class<?> redefined, ProtectionDomain domain, byte[] content) {
        final Set<String> members = name == null ? null : wanted.get(name);
        if (members == null) return null;
        try {
            ClassReader reader = new ClassReader(content);
            ClassWriter writer = new ClassWriter(reader, 0);
            final Set<String> secrets = secrets(reader, members);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public void visit(int version, int access, String self, String signature, String superName, String[] interfaces) {
                    super.visit(version, classes.contains(self) ? open(access) : access, self, signature, superName, interfaces);
                }

                @Override
                public void visitInnerClass(String self, String outer, String inner, int access) {
                    super.visitInnerClass(self, outer, inner, classes.contains(self) ? open(access) : access);
                }

                @Override
                public FieldVisitor visitField(int access, String field, String desc, String signature, Object value) {
                    return super.visitField(members.contains(field) ? open(access) : access, field, desc, signature, value);
                }

                @Override
                public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                    MethodVisitor next = super.visitMethod(members.contains(method + desc) ? open(access) : access, method, desc, signature, exceptions);
                    if (secrets.isEmpty()) return next;
                    // A class below may have a method of the same name. It must not come between this class and its own.
                    return new MethodVisitor(Opcodes.ASM9, next) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String called, String form, boolean itf) {
                            boolean own = opcode == Opcodes.INVOKEVIRTUAL && owner.equals(name) && secrets.contains(called + form);
                            super.visitMethodInsn(own ? Opcodes.INVOKESPECIAL : opcode, owner, called, form, itf);
                        }
                    };
                }
            }, 0);
            return writer.toByteArray();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Those of the members that are private methods of objects. */
    private static Set<String> secrets(ClassReader reader, Set<String> members) {
        Set<String> found = new HashSet<>();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                boolean secret = (access & Opcodes.ACC_PRIVATE) != 0 && (access & Opcodes.ACC_STATIC) == 0 && !method.equals("<init>");
                if (secret && members.contains(method + desc)) found.add(method + desc);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found;
    }

    private static int open(int access) {
        return access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED | Opcodes.ACC_FINAL) | Opcodes.ACC_PUBLIC;
    }
}
