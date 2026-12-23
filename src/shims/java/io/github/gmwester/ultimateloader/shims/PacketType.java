package io.github.gmwester.ultimateloader.shims;

import java.util.function.Function;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** The type of a {@link FabricPacket}. */
public final class PacketType<T extends FabricPacket> {
    private final ResourceLocation id;
    private final Function<FriendlyByteBuf, T> reader;

    private PacketType(ResourceLocation id, Function<FriendlyByteBuf, T> reader) {
        this.id = id;
        this.reader = reader;
    }

    public static <P extends FabricPacket> PacketType<P> create(ResourceLocation id, Function<FriendlyByteBuf, P> reader) {
        return new PacketType<>(id, reader);
    }

    public ResourceLocation getId() {
        return id;
    }

    public T read(FriendlyByteBuf buffer) {
        return reader.apply(buffer);
    }
}
