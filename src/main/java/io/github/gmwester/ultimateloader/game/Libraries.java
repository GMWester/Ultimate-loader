package io.github.gmwester.ultimateloader.game;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/** Everything in another source that is not the game itself: the API of a mod loader, for example. */
public final class Libraries implements GameIndex.Outlines {
    private final ClassSource all;
    private final UnaryOperator<String> names;

    public Libraries(ClassSource all) {
        this(all, UnaryOperator.identity());
    }

    /** @param names what to call the game's classes where a library mentions them */
    public Libraries(ClassSource all, UnaryOperator<String> names) {
        this.all = all;
        this.names = names;
    }

    private static boolean isGames(String name) {
        // Mojang's other packages are libraries with files of their own.
        return name.startsWith("net/minecraft/") || name.startsWith("com/mojang/blaze3d/") || name.startsWith("com/mojang/math/") || name.startsWith("com/mojang/realmsclient/");
    }

    @Override
    public ClassInfo outline(String name) {
        if (isGames(name)) return null;
        if (all instanceof GameIndex.Outlines) return renamed(((GameIndex.Outlines) all).outline(name));
        byte[] content = all.find(name);
        return content == null ? null : renamed(ClassInfo.read(content));
    }

    private ClassInfo renamed(ClassInfo old) {
        if (old == null) return null;
        List<String> interfaces = new ArrayList<>();
        for (String i : old.interfaces) interfaces.add(names.apply(i));
        ClassInfo now = new ClassInfo(old.name, old.access, old.superName == null ? null : names.apply(old.superName), interfaces);
        for (MemberInfo method : old.methods.values()) now.addMethod(method.name, desc(method.desc), method.access);
        for (MemberInfo field : old.fields.values()) now.addField(field.name, desc(field.desc), field.access);
        return now;
    }

    private String desc(String desc) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < desc.length(); i++) {
            int end = desc.charAt(i) == 'L' ? desc.indexOf(';', i) : i;
            if (end == i) {
                out.append(desc.charAt(i));
            } else {
                out.append('L').append(names.apply(desc.substring(i + 1, end))).append(';');
                i = end;
            }
        }
        return out.toString();
    }

    @Override
    public byte[] find(String name) {
        return isGames(name) ? null : all.find(name);
    }

    @Override
    public Set<String> names() {
        Set<String> names = new HashSet<>();
        for (String name : all.names()) {
            if (!isGames(name)) names.add(name);
        }
        return names;
    }
}
