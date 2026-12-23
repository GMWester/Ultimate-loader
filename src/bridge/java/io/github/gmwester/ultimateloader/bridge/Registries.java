package io.github.gmwester.ultimateloader.bridge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/** Opens the registries of the host for a moment, so that Fabric mods can add to all of them at once. */
final class Registries {
    private Registries() {}

    /** @param registrar the class that is about to let mods register things. It closes everything again afterwards. */
    static void open(Class<?> registrar) {
        try {
            Method all = registrar.getDeclaredMethod("unfreezeData");
            all.setAccessible(true);
            all.invoke(null);
        } catch (NoSuchMethodException e) {
            // Not needed before 1.18.2, and since 26.1 it has just been done.
        } catch (ReflectiveOperationException | RuntimeException e) {
            FabricStart.say("The registries could not be opened: " + e);
        }
        // Forge keeps lists of its own next to the game's, each with a lock of its own.
        try {
            Class<?> manager = Class.forName("net.minecraftforge.registries.RegistryManager", true, registrar.getClassLoader());
            Field active = manager.getField("ACTIVE");
            Field registries = manager.getDeclaredField("registries");
            registries.setAccessible(true);
            for (Object registry : ((Map<?, ?>) registries.get(active.get(null))).values()) {
                Method unfreeze = registry.getClass().getMethod("unfreeze");
                unfreeze.setAccessible(true);
                unfreeze.invoke(registry);
            }
        } catch (ClassNotFoundException e) {
            // NeoForge has none.
        } catch (ReflectiveOperationException | RuntimeException e) {
            FabricStart.say("Forge's registries could not be opened: " + e);
        }
    }
}
