package io.github.gmwester.ultimateloader.shims;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;

/** Since 1.20.5 an entity's values are declared to a builder the game hands over, before the values themselves exist. */
public final class EntityData {
    private EntityData() {}

    public static <T> void define(SynchedEntityData none, EntityDataAccessor<T> accessor, T value, SynchedEntityData.Builder builder) {
        if (builder != null) builder.define(accessor, value);
    }
}
