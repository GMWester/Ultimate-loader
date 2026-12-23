package net.minecraft.world.level.block.state.properties;

import java.util.Collection;
import java.util.function.Predicate;
import net.minecraft.core.Direction;

/** A sketch. */
public class DirectionProperty extends EnumProperty<Direction> {
    public static native DirectionProperty create(String name);

    public static native DirectionProperty create(String name, Predicate<Direction> which);

    public static native DirectionProperty create(String name, Direction... which);

    public static native DirectionProperty create(String name, Collection<Direction> which);
}
