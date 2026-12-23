package io.github.gmwester.ultimateloader.shims;

import java.lang.reflect.Method;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.DimensionDataStorage;

/** Data that mods keep with a world. How it is announced has changed three times. */
public final class Saved {
    private Saved() {}

    public static <T extends SavedData> T compute(DimensionDataStorage storage, Function<CompoundTag, T> read, Supplier<T> make, String id) {
        return storage.computeIfAbsent(new SavedData.Factory<>(make, (tag, registries) -> read.apply(tag), DataFixTypes.SAVED_DATA_COMMAND_STORAGE), id);
    }

    public static <T extends SavedData> T get(DimensionDataStorage storage, Function<CompoundTag, T> read, String id) {
        return storage.get(new SavedData.Factory<>(() -> null, (tag, registries) -> read.apply(tag), DataFixTypes.SAVED_DATA_COMMAND_STORAGE), id);
    }

    public static <T extends SavedData> T computeTyped(DimensionDataStorage storage, Function<CompoundTag, T> read, Supplier<T> make, String id) {
        return storage.computeIfAbsent(type(read, make, id));
    }

    public static <T extends SavedData> T getTyped(DimensionDataStorage storage, Function<CompoundTag, T> read, String id) {
        return storage.get(type(read, () -> null, id));
    }

    private static <T extends SavedData> SavedDataType<T> type(Function<CompoundTag, T> read, Supplier<T> make, String id) {
        return new SavedDataType<>(id, make, CompoundTag.CODEC.xmap(read, Saved::write), DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    }

    /** The game no longer has the method mods have written for this, so it is found by its shape. */
    private static CompoundTag write(SavedData data) {
        for (Class<?> type = data.getClass(); type != null && type != SavedData.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                Class<?>[] takes = method.getParameterTypes();
                if (method.getReturnType() != CompoundTag.class || takes.length == 0 || takes[0] != CompoundTag.class || method.isSynthetic()) continue;
                Object[] with = new Object[takes.length];
                with[0] = new CompoundTag();
                try {
                    method.setAccessible(true);
                    return (CompoundTag) method.invoke(data, with);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    throw new IllegalStateException("Could not save " + data.getClass().getName(), e);
                }
            }
        }
        return new CompoundTag();
    }
}
