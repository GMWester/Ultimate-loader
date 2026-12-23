package io.github.gmwester.ultimateloader.shims;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.neoforged.neoforge.common.extensions.IPlayerExtension;

/** Opening a screen with slots for a player. */
public final class Menus {
    private Menus() {}

    public static void open(ServerPlayer player, MenuProvider menu, BlockPos pos) {
        ((IPlayerExtension) (Object) player).openMenu(menu, pos);
    }

    public static void open(ServerPlayer player, MenuProvider menu, Consumer<FriendlyByteBuf> writer) {
        ((IPlayerExtension) (Object) player).openMenu(menu, data -> writer.accept(data));
    }
}
