package io.github.gmwester.ultimateloader.shims;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Settings of mods. */
public final class Settings {
    private Settings() {}

    /** Before the file was read Forge gave the default. NeoForge ends the game instead. */
    public static Object get(ModConfigSpec.ConfigValue<?> setting) {
        try {
            return setting.get();
        } catch (IllegalStateException e) {
            return setting.getDefault();
        }
    }
}
