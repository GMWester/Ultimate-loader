package net.minecraft.world.level.block.state.properties;

import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.util.StringRepresentable;

/** A sketch. */
public class EnumProperty<T extends Enum<T> & StringRepresentable> extends Property<T> {
    public static native <T extends Enum<T> & StringRepresentable> EnumProperty<T> create(String name, Class<T> type);

    public static native <T extends Enum<T> & StringRepresentable> EnumProperty<T> create(String name, Class<T> type, Predicate<T> which);

    public static native <T extends Enum<T> & StringRepresentable> EnumProperty<T> create(String name, Class<T> type, T... which);

    public static native <T extends Enum<T> & StringRepresentable> EnumProperty<T> create(String name, Class<T> type, Collection<T> which);

    public static native <T extends Enum<T> & StringRepresentable> EnumProperty<T> create(String name, Class<T> type, List<T> which);
}
