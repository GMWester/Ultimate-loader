package net.minecraft.world.item;

import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentHolder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** A sketch. */
public final class ItemStack implements DataComponentHolder {
    public static final ItemStack EMPTY = null;
    public static final Codec<ItemStack> OPTIONAL_CODEC = null;
    public static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> OPTIONAL_STREAM_CODEC = null;

    public <T> T set(DataComponentType<T> type, T value) { throw new AssertionError(); }

    public <T> T remove(DataComponentType<? extends T> type) { throw new AssertionError(); }
}
