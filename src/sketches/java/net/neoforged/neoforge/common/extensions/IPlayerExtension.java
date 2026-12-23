package net.neoforged.neoforge.common.extensions;

import java.util.OptionalInt;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.MenuProvider;

/** A sketch. */
public interface IPlayerExtension {
    OptionalInt openMenu(MenuProvider menu, BlockPos pos);

    OptionalInt openMenu(MenuProvider menu, Consumer<RegistryFriendlyByteBuf> writer);
}
