package io.github.gmwester.ultimateloader.shims;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

/** Items on their way to and from disk and network. Since 1.20.5 that takes the registries of the world they are in. */
public final class Stacks {
    private Stacks() {}

    /** For when nobody says which world it is about. It knows everything but what data packs define. */
    public static RegistryAccess registries() {
        return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    public static CompoundTag save(ItemStack stack, CompoundTag into, HolderLookup.Provider registries) {
        Tag saved = ItemStack.OPTIONAL_CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), stack).result().orElse(null);
        if (saved instanceof CompoundTag) into.merge((CompoundTag) saved);
        return into;
    }

    public static ItemStack load(CompoundTag tag, HolderLookup.Provider registries) {
        return ItemStack.OPTIONAL_CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), tag).result().orElse(ItemStack.EMPTY);
    }

    private static RegistryFriendlyByteBuf buffer(FriendlyByteBuf buffer, RegistryAccess registries) {
        return buffer instanceof RegistryFriendlyByteBuf ? (RegistryFriendlyByteBuf) buffer : new RegistryFriendlyByteBuf((ByteBuf) buffer, registries);
    }

    public static FriendlyByteBuf write(FriendlyByteBuf to, ItemStack stack, RegistryAccess registries) {
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer(to, registries), stack);
        return to;
    }

    public static ItemStack read(FriendlyByteBuf from, RegistryAccess registries) {
        return ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer(from, registries));
    }
}
