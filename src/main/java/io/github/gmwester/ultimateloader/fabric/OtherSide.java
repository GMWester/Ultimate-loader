package io.github.gmwester.ultimateloader.fabric;

import io.github.gmwester.ultimateloader.host.Side;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Loaders leave out parts of a mod that are marked as being for the other side. Forge knows nothing of
 * Fabric's marks, and newer versions of NeoForge do not even follow their own in mods.
 */
public final class OtherSide {
    private static final java.util.Set<String> MARKS = new HashSet<>(java.util.Arrays.asList("Lnet/fabricmc/api/Environment;", "Lnet/minecraftforge/api/distmarker/OnlyIn;",
            "Lnet/neoforged/api/distmarker/OnlyIn;", "Lnet/minecraftforge/fml/relauncher/SideOnly;", "Lcpw/mods/fml/relauncher/SideOnly;"));
    private static final String INTERFACE = "Lnet/fabricmc/api/EnvironmentInterface;";
    private static final String INTERFACES = "Lnet/fabricmc/api/EnvironmentInterfaces;";

    private OtherSide() {}

    /** Returns the same array when there is nothing to leave out. */
    public static byte[] remove(byte[] content, Side side) {
        String other = side == Side.CLIENT ? "SERVER" : "CLIENT";
        ClassReader reader = new ClassReader(content);
        Set<String> interfaces = new HashSet<>();
        Set<String> members = new HashSet<>();
        reader.accept(new Finder(other, interfaces, members), ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (interfaces.isEmpty() && members.isEmpty()) return content;
        if (!members.isEmpty()) alone(reader, members);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] all) {
                List<String> left = new ArrayList<>();
                for (String one : all == null ? new String[0] : all) {
                    if (!interfaces.contains(one)) left.add(one);
                }
                super.visit(version, access, name, interfaces.isEmpty() ? signature : null, superName, left.toArray(new String[0]));
            }

            @Override
            public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                return members.contains(name + " " + desc) ? null : super.visitField(access, name, desc, signature, value);
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                return members.contains(name + desc) ? null : super.visitMethod(access, name, desc, signature, exceptions);
            }
        }, 0);
        return writer.toByteArray();
    }

    /** Adds the class's own methods that nobody can call once the others are gone. */
    private static void alone(ClassReader reader, Set<String> gone) {
        ClassNode node = new ClassNode();
        reader.accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        Map<String, Set<String>> calls = new HashMap<>();
        for (MethodNode method : node.methods) {
            Set<String> called = new HashSet<>();
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode && ((MethodInsnNode) insn).owner.equals(node.name)) {
                    called.add(((MethodInsnNode) insn).name + ((MethodInsnNode) insn).desc);
                } else if (insn instanceof InvokeDynamicInsnNode) {
                    for (Object argument : ((InvokeDynamicInsnNode) insn).bsmArgs) {
                        if (argument instanceof Handle && ((Handle) argument).getOwner().equals(node.name)) called.add(((Handle) argument).getName() + ((Handle) argument).getDesc());
                    }
                }
            }
            calls.put(method.name + method.desc, called);
        }
        for (boolean again = true; again; ) {
            again = false;
            Set<String> left = new HashSet<>();
            Set<String> before = new HashSet<>();
            for (Map.Entry<String, Set<String>> method : calls.entrySet()) (gone.contains(method.getKey()) ? before : left).addAll(method.getValue());
            for (MethodNode method : node.methods) {
                String key = method.name + method.desc;
                if ((method.access & Opcodes.ACC_PRIVATE) != 0 && before.contains(key) && !left.contains(key)) again |= gone.add(key);
            }
        }
    }

    private static final class Finder extends ClassVisitor {
        private final String other;
        private final Set<String> interfaces;
        private final Set<String> members;

        Finder(String other, Set<String> interfaces, Set<String> members) {
            super(Opcodes.ASM9);
            this.other = other;
            this.interfaces = interfaces;
            this.members = members;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
            if (desc.equals(INTERFACE)) return new OneInterface();
            if (!desc.equals(INTERFACES)) return null;
            return new AnnotationVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitArray(String name) {
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String name, String desc) {
                            return new OneInterface();
                        }
                    };
                }
            };
        }

        private final class OneInterface extends AnnotationVisitor {
            private String side;
            private String type;

            OneInterface() {
                super(Opcodes.ASM9);
            }

            @Override
            public void visitEnum(String name, String desc, String value) {
                side = value;
            }

            @Override
            public void visit(String name, Object value) {
                if (value instanceof Type) type = ((Type) value).getInternalName();
            }

            @Override
            public void visitEnd() {
                if (other.equals(side) && type != null) interfaces.add(type);
            }
        }

        private AnnotationVisitor mark(String desc, String member) {
            if (!MARKS.contains(desc)) return null;
            return new AnnotationVisitor(Opcodes.ASM9) {
                @Override
                public void visitEnum(String name, String desc, String value) {
                    if (value.replace("DEDICATED_", "").equals(other)) members.add(member);
                }
            };
        }

        @Override
        public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
            return new FieldVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String type, boolean visible) {
                    return mark(type, name + " " + desc);
                }
            };
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String type, boolean visible) {
                    return mark(type, name + desc);
                }
            };
        }
    }
}
