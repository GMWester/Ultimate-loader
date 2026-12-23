package io.github.gmwester.ultimateloader.shims;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Properties of blocks. Two that are alike were as good as one until 1.21, and mods make them again and again, for example in a class and in
 * the one it comes from. The game only takes the very same object since then, so mods get the same one for the same words.
 */
public final class Props {
    private static final Map<Object, Object> KNOWN = new HashMap<>();

    private Props() {}

    @SuppressWarnings("unchecked")
    private static <P> P same(P property) {
        synchronized (KNOWN) {
            if (KNOWN.isEmpty()) {
                for (Field field : BlockStateProperties.class.getFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) || !Property.class.isAssignableFrom(field.getType())) continue;
                    try {
                        Object games = field.get(null);
                        if (games != null) KNOWN.putIfAbsent(games, games);
                    } catch (IllegalAccessException e) {
                        // Then a mod's own is used.
                    }
                }
            }
            Object before = KNOWN.putIfAbsent(property, property);
            return before != null && before.getClass() == property.getClass() ? (P) before : property;
        }
    }

    public static BooleanProperty yesNo(String name) {
        return same(BooleanProperty.create(name));
    }

    public static IntegerProperty number(String name, int min, int max) {
        return same(IntegerProperty.create(name, min, max));
    }

    public static <T extends Enum<T> & StringRepresentable> EnumProperty<T> choice(String name, Class<T> type) {
        return same(EnumProperty.create(name, type));
    }

    public static <T extends Enum<T> & StringRepresentable> EnumProperty<T> choice(String name, Class<T> type, Predicate<T> which) {
        return same(EnumProperty.create(name, type, which));
    }

    public static <T extends Enum<T> & StringRepresentable> EnumProperty<T> choice(String name, Class<T> type, T[] which) {
        return same(EnumProperty.create(name, type, which));
    }

    public static <T extends Enum<T> & StringRepresentable> EnumProperty<T> choice(String name, Class<T> type, Collection<T> which) {
        return same(EnumProperty.create(name, type, which));
    }

    public static <T extends Enum<T> & StringRepresentable> EnumProperty<T> listed(String name, Class<T> type, Collection<T> which) {
        List<T> list = new ArrayList<>(which);
        return same(EnumProperty.create(name, type, list));
    }

    public static DirectionProperty direction(String name) {
        return same(DirectionProperty.create(name));
    }

    public static DirectionProperty direction(String name, Predicate<Direction> which) {
        return same(DirectionProperty.create(name, which));
    }

    public static DirectionProperty direction(String name, Direction[] which) {
        return same(DirectionProperty.create(name, which));
    }

    public static DirectionProperty direction(String name, Collection<Direction> which) {
        return same(DirectionProperty.create(name, which));
    }

    public static EnumProperty<Direction> facing(String name) {
        return same(EnumProperty.create(name, Direction.class));
    }

    public static EnumProperty<Direction> facing(String name, Predicate<Direction> which) {
        return same(EnumProperty.create(name, Direction.class, which));
    }

    public static EnumProperty<Direction> facing(String name, Direction[] which) {
        return same(EnumProperty.create(name, Direction.class, which));
    }

    public static EnumProperty<Direction> facing(String name, Collection<Direction> which) {
        return listed(name, Direction.class, which);
    }
}
