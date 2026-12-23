package io.github.gmwester.ultimateloader.bridge;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.impl.FabricLoaderImpl;

/** Starts the Fabric mods. The agent has Forge or NeoForge call this right before its own mods register things. */
public final class FabricStart {
    private static boolean started;

    private FabricStart() {}

    /** @param registrar the class of the host this is called from */
    public static synchronized void run(Class<?> registrar) {
        if (started) return;
        started = true;
        Registries.open(registrar);
        FabricLoaderImpl loader = FabricLoaderImpl.INSTANCE;
        java.util.Set<String> all = new java.util.HashSet<>();
        for (EntrypointContainer<PreLaunchEntrypoint> e : loader.getEntrypointContainers("preLaunch", PreLaunchEntrypoint.class)) {
            attempt(e, "preLaunch", all, () -> e.getEntrypoint().onPreLaunch());
        }
        for (EntrypointContainer<ModInitializer> e : loader.getEntrypointContainers("main", ModInitializer.class)) {
            attempt(e, "main", all, () -> e.getEntrypoint().onInitialize());
        }
        if (FabricMods.isClient()) {
            for (EntrypointContainer<ClientModInitializer> e : loader.getEntrypointContainers("client", ClientModInitializer.class)) {
                attempt(e, "client", all, () -> e.getEntrypoint().onInitializeClient());
            }
        } else {
            for (EntrypointContainer<DedicatedServerModInitializer> e : loader.getEntrypointContainers("server", DedicatedServerModInitializer.class)) {
                attempt(e, "server", all, () -> e.getEntrypoint().onInitializeServer());
            }
        }
        say("Started " + all.size() + " Fabric mods.");
    }

    private static void attempt(EntrypointContainer<?> entry, String key, java.util.Set<String> started, Runnable start) {
        try {
            start.run();
            started.add(entry.getProvider().getMetadata().getId());
        } catch (RuntimeException | LinkageError e) {
            failed(entry.getProvider(), key, e);
        }
    }

    static void failed(net.fabricmc.loader.api.ModContainer mod, String key, Throwable error) {
        say(mod.getMetadata().getName() + " could not be started (" + key + ").");
        error.printStackTrace(System.out);
    }

    static void say(String text) {
        System.out.println("[Ultimate Loader] " + text);
    }
}
