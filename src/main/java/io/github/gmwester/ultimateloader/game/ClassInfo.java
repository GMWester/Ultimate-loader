package io.github.gmwester.ultimateloader.game;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** The outside of a class: its parents and what it declares, without any code. */
public final class ClassInfo {
    public final String name;
    public final int access;
    /** Null only for java/lang/Object. */
    public final String superName;
    public final List<String> interfaces;
    /** Filed under name + desc. */
    public final Map<String, MemberInfo> methods = new LinkedHashMap<>();
    /** Filed under name. The desc is on the entry. */
    public final Map<String, MemberInfo> fields = new LinkedHashMap<>();

    ClassInfo(String name, int access, String superName, List<String> interfaces) {
        this.name = name;
        this.access = access;
        this.superName = superName;
        this.interfaces = interfaces;
    }

    void addMethod(String name, String desc, int access) {
        methods.put(name + desc, new MemberInfo(this, name, desc, access));
    }

    void addField(String name, String desc, int access) {
        fields.put(name, new MemberInfo(this, name, desc, access));
    }

    public boolean isInterface() {
        return (access & Opcodes.ACC_INTERFACE) != 0;
    }

    public boolean isFinal() {
        return (access & Opcodes.ACC_FINAL) != 0;
    }

    public boolean isAbstract() {
        return (access & Opcodes.ACC_ABSTRACT) != 0;
    }

    /** Its parent class and interfaces, parent first. */
    public List<String> parents() {
        List<String> parents = new ArrayList<>();
        if (superName != null) parents.add(superName);
        parents.addAll(interfaces);
        return parents;
    }

    public List<MemberInfo> methodsNamed(String wanted) {
        List<MemberInfo> found = new ArrayList<>();
        for (MemberInfo method : methods.values()) {
            if (method.name.equals(wanted)) found.add(method);
        }
        return found;
    }

    public static ClassInfo read(byte[] content) {
        final ClassInfo[] result = new ClassInfo[1];
        new ClassReader(content).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                List<String> list = new ArrayList<>();
                if (interfaces != null) java.util.Collections.addAll(list, interfaces);
                result[0] = new ClassInfo(name, access, superName, list);
            }

            @Override
            public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                result[0].addField(name, desc, access);
                return null;
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                result[0].addMethod(name, desc, access);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return result[0];
    }

    @Override
    public String toString() {
        return name;
    }
}
