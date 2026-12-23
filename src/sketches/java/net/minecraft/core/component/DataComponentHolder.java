package net.minecraft.core.component;

/** A sketch. */
public interface DataComponentHolder {
    default <T> T get(DataComponentType<? extends T> type) { throw new AssertionError(); }

    default boolean has(DataComponentType<?> type) { throw new AssertionError(); }
}
