package net.neoforged.fml;

/** A sketch. */
public class ModLoadingContext {
    public static native ModLoadingContext get();

    public native String getActiveNamespace();
}
