package io.github.gmwester.ultimateloader.game;

import org.objectweb.asm.Opcodes;

/** A method or field as a class declares it. */
public final class MemberInfo {
    public final ClassInfo owner;
    public final String name;
    public final String desc;
    public final int access;

    MemberInfo(ClassInfo owner, String name, String desc, int access) {
        this.owner = owner;
        this.name = name;
        this.desc = desc;
        this.access = access;
    }

    public boolean isStatic() {
        return (access & Opcodes.ACC_STATIC) != 0;
    }

    public boolean isPrivate() {
        return (access & Opcodes.ACC_PRIVATE) != 0;
    }

    public boolean isPublic() {
        return (access & Opcodes.ACC_PUBLIC) != 0;
    }

    public boolean isAbstract() {
        return (access & Opcodes.ACC_ABSTRACT) != 0;
    }

    public boolean isFinal() {
        return (access & Opcodes.ACC_FINAL) != 0;
    }

    @Override
    public String toString() {
        return owner.name + "." + name + desc;
    }
}
