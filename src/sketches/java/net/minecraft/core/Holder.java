package net.minecraft.core;

/** A sketch. */
public interface Holder<T> {
    /** A sketch. */
    class Reference<T> implements Holder<T> {
        public native void bindValue(T value);
    }
}
