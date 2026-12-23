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
        int count = 0;
        for (EntrypointContainer<PreLaunchEntrypoint> e : loader.getEntrypointContainers("preLaunch", PreLaunchEntrypoint.class)) {
            attempt(e, "preLaunch", () -> e.getEntrypoint().onPreLaunch());
        }
        for (EntrypointContainer<ModInitializer> e : loader.getEntrypointContainers("main", ModInitializer.class)) {
            count += attempt(e, "main", () -> e.getEntrypoint().onInitialize());
        }
        if (FabricMods.isClient()) {
            for (EntrypointContainer<ClientModInitializer> e : loader.getEntrypointContainers("client", ClientModInitializer.class)) {
                attempt(e, "client", () -> e.getEntrypoint().onInitializeClient());
            }
        } else {
            for (EntrypointContainer<DedicatedServerModInitializer> e : loader.getEntrypointContainers("server", DedicatedServerModInitializer.class)) {
                attempt(e, "server", () -> e.getEntrypoint().onInitializeServer());
            }
        }
        say("Started " + count + " Fabric mods.");
    }

    private static int attempt(EntrypointContainer<?> entry, String key, Runnable start) {
        try {
            start.run();
            return 1;
        } catch (RuntimeException | LinkageError e) {
            failed(entry.getProvider(), key, e);
            return 0;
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
