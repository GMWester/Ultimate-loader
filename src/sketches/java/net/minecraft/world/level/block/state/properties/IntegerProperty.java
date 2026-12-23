package net.minecraft.world.level.block.state.properties;

/** A sketch. */
public class IntegerProperty extends Property<Integer> {
    public static native IntegerProperty create(String name, int min, int max);
}
