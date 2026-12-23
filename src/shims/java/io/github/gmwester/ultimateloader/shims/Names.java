package io.github.gmwester.ultimateloader.shims;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceLocation;

/** Checks of the names things are registered under. */
public final class Names {
    private Names() {}

    public static boolean isValid(String text) {
        return ResourceLocation.tryParse(text) != null;
    }

    /** Since 1.21.11. */
    public static boolean isValidIdentifier(String text) {
        return Identifier.tryParse(text) != null;
    }
}
