package io.github.gmwester.ultimateloader.shims;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;

/** Numbers for what players may do became names with 1.21.11. */
public final class Permission {
    private Permission() {}

    public static boolean has(CommandSourceStack source, int level) {
        return has(source.permissions(), level);
    }

    public static boolean has(PermissionSet permissions, int level) {
        if (level <= 0) return true;
        return permissions.hasPermission(level == 1 ? Permissions.COMMANDS_MODERATOR : level == 2 ? Permissions.COMMANDS_GAMEMASTER
                : level == 3 ? Permissions.COMMANDS_ADMIN : Permissions.COMMANDS_OWNER);
    }
}
