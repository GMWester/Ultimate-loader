package io.github.gmwester.ultimateloader.shims;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.LogicalSide;
import org.apache.commons.lang3.tuple.Pair;

/** Which way a packet goes, as Forge had it. */
public enum NetworkDirection {
    PLAY_TO_SERVER, PLAY_TO_CLIENT, LOGIN_TO_SERVER, LOGIN_TO_CLIENT;

    public LogicalSide getOriginationSide() {
        return this == PLAY_TO_SERVER || this == LOGIN_TO_SERVER ? LogicalSide.CLIENT : LogicalSide.SERVER;
    }

    public LogicalSide getReceptionSide() {
        return reply().getOriginationSide();
    }

    public BuiltPacket buildPacket(Pair<FriendlyByteBuf, Integer> content, ResourceLocation name) {
        return new BuiltPacket(this, name, content.getLeft());
    }

    public NetworkDirection reply() {
        return this == PLAY_TO_SERVER ? PLAY_TO_CLIENT : this == PLAY_TO_CLIENT ? PLAY_TO_SERVER : this == LOGIN_TO_SERVER ? LOGIN_TO_CLIENT : LOGIN_TO_SERVER;
    }
}
