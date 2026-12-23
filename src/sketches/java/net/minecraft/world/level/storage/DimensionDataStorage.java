package net.minecraft.world.level.storage;

import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** A sketch. */
public class DimensionDataStorage {
    public <T extends SavedData> T computeIfAbsent(SavedData.Factory<T> factory, String id) { throw new AssertionError(); }

    public <T extends SavedData> T get(SavedData.Factory<T> factory, String id) { throw new AssertionError(); }

    public <T extends SavedData> T computeIfAbsent(SavedDataType<T> type) { throw new AssertionError(); }

    public <T extends SavedData> T get(SavedDataType<T> type) { throw new AssertionError(); }
}
