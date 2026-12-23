package net.minecraft.world.level.saveddata;

import java.util.function.BiFunction;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixTypes;

/** A sketch. */
public abstract class SavedData {
    /** A sketch, as it was from 1.20.5 to 1.21.4. */
    public static final class Factory<T extends SavedData> {
        public Factory(Supplier<T> make, BiFunction<CompoundTag, HolderLookup.Provider, T> read, DataFixTypes fixes) { throw new AssertionError(); }
    }
}
