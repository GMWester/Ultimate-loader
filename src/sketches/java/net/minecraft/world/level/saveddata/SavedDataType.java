package net.minecraft.world.level.saveddata;

import com.mojang.serialization.Codec;
import java.util.function.Supplier;
import net.minecraft.util.datafix.DataFixTypes;

/** A sketch. */
public final class SavedDataType<T extends SavedData> {
    public SavedDataType(String id, Supplier<T> make, Codec<T> codec, DataFixTypes fixes) { throw new AssertionError(); }
}
