package net.neoforged.neoforge.common;

/** A sketch. */
public class ModConfigSpec {
    /** A sketch. */
    public static class ConfigValue<T> {
        public native T get();

        public native T getDefault();
    }
}
