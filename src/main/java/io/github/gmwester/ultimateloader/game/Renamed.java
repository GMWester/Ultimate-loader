package io.github.gmwester.ultimateloader.game;

import io.github.gmwester.ultimateloader.names.MemberNames;
import io.github.gmwester.ultimateloader.names.NameTable;
import io.github.gmwester.ultimateloader.names.Namespace;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/** A game file with scrambled names, seen under readable ones. */
public final class Renamed implements GameIndex.Outlines {
    private final ClassSource scrambled;
    private final GameIndex original;
    private final NameTable table;
    private final Namespace namespace;

    public Renamed(ClassSource scrambled, NameTable table, Namespace namespace) {
        this.scrambled = scrambled;
        this.original = new GameIndex(scrambled);
        this.table = table;
        this.namespace = namespace;
    }

    @Override
    public ClassInfo outline(String name) {
        String hidden = table.mapClass(namespace, Namespace.OFFICIAL, name);
        ClassInfo source = original.get(hidden);
        if (source == null || GameIndex.isJavas(hidden) || !to(source.name).equals(name)) return null;
        List<String> interfaces = new ArrayList<>();
        for (String i : source.interfaces) interfaces.add(to(i));
        ClassInfo result = new ClassInfo(name, source.access, source.superName == null ? null : to(source.superName), interfaces);
        for (MemberInfo method : source.methods.values()) {
            result.addMethod(methodName(source, method), table.mapDesc(Namespace.OFFICIAL, namespace, method.desc), method.access);
        }
        for (MemberInfo field : source.fields.values()) {
            MemberNames names = table.field(Namespace.OFFICIAL, source.name, field.name);
            result.addField(names == null ? field.name : names.name(namespace), table.mapDesc(Namespace.OFFICIAL, namespace, field.desc), field.access);
        }
        return result;
    }

    private String to(String hidden) {
        return table.mapClass(Namespace.OFFICIAL, namespace, hidden);
    }

    /** Fabric's table lists a method once, where it first appears. Overrides have to look up to it. */
    private String methodName(ClassInfo owner, MemberInfo method) {
        if (method.name.startsWith("<")) return method.name;
        MemberNames own = table.method(Namespace.OFFICIAL, owner.name, method.name, method.desc);
        if (own != null && own.isNamed(namespace)) return own.name(namespace);
        if (!method.isPrivate() && !method.isStatic()) {
            for (ClassInfo above : original.lineage(owner.name)) {
                MemberNames names = table.method(Namespace.OFFICIAL, above.name, method.name, method.desc);
                if (names != null && names.isNamed(namespace)) return names.name(namespace);
            }
        }
        return method.name;
    }

    /** The class file itself under the new names, for the few classes whose code has to be looked at. */
    @Override
    public byte[] find(String name) {
        byte[] content = scrambled.find(table.mapClass(namespace, Namespace.OFFICIAL, name));
        if (content == null) return null;
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(content).accept(new ClassRemapper(writer, new Remapper(Opcodes.ASM9) {
            @Override
            public String map(String hidden) {
                return to(hidden);
            }

            @Override
            public String mapMethodName(String owner, String method, String desc) {
                if (owner.charAt(0) == '[') return method;
                MemberInfo found = original.method(owner, method, desc);
                return found == null || GameIndex.isJavas(found.owner.name) ? method : methodName(found.owner, found);
            }

            @Override
            public String mapFieldName(String owner, String field, String desc) {
                MemberInfo found = original.field(owner, field, desc);
                MemberNames names = found == null ? null : table.field(Namespace.OFFICIAL, found.owner.name, field);
                return names == null ? field : names.name(namespace);
            }
        }), ClassReader.SKIP_DEBUG);
        return writer.toByteArray();
    }

    @Override
    public Set<String> names() {
        Set<String> names = new HashSet<>();
        for (String hidden : scrambled.names()) names.add(to(hidden));
        return names;
    }
}
