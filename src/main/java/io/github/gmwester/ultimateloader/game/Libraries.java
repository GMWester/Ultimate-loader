package io.github.gmwester.ultimateloader.game;

import java.util.HashSet;
import java.util.Set;

/** Everything in another source that is not the game itself: the API of a mod loader, for example. */
public final class Libraries implements GameIndex.Outlines {
    private final ClassSource all;

    public Libraries(ClassSource all) {
        this.all = all;
    }

    private static boolean isGames(String name) {
        // Mojang's other packages are libraries with files of their own.
        return name.startsWith("net/minecraft/") || name.startsWith("com/mojang/blaze3d/") || name.startsWith("com/mojang/math/") || name.startsWith("com/mojang/realmsclient/");
    }

    @Override
    public ClassInfo outline(String name) {
        if (isGames(name)) return null;
        if (all instanceof GameIndex.Outlines) return ((GameIndex.Outlines) all).outline(name);
        byte[] content = all.find(name);
        return content == null ? null : ClassInfo.read(content);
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
