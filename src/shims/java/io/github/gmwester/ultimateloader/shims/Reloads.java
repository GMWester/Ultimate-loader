package io.github.gmwester.ultimateloader.shims;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

/** Whoever wants to know when resources are read again needs a name since 1.21.4. */
public final class Reloads {
    private static final Set<String> USED = new HashSet<>();

    private Reloads() {}

    private static synchronized String name(PreparableReloadListener listener) {
        String plain = listener.getClass().getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_");
        String name = plain;
        for (int i = 2; !USED.add(name); i++) name = plain + i;
        return name;
    }

    public static void add(AddServerReloadListenersEvent event, PreparableReloadListener listener) {
        event.addListener(Names.of("ultimateloader", name(listener)), listener);
    }

    public static void add(AddClientReloadListenersEvent event, PreparableReloadListener listener) {
        event.addListener(Names.of("ultimateloader", name(listener)), listener);
    }
}
