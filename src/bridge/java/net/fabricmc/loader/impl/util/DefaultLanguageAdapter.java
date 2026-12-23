package net.fabricmc.loader.impl.util;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandleProxies;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.LanguageAdapterException;
import net.fabricmc.loader.api.ModContainer;

/** Turns the text of an entrypoint, such as {@code a.Mod} or {@code a.Mod::start}, into an object. */
public final class DefaultLanguageAdapter implements LanguageAdapter {
    public static final DefaultLanguageAdapter INSTANCE = new DefaultLanguageAdapter();

    private DefaultLanguageAdapter() {}

    @Override
    public <T> T create(ModContainer mod, String value, Class<T> type) throws LanguageAdapterException {
        String[] parts = value.split("::");
        try {
            Class<?> owner = Class.forName(parts[0], true, DefaultLanguageAdapter.class.getClassLoader());
            if (parts.length == 1) return type.cast(make(owner));
            for (Field field : owner.getDeclaredFields()) {
                if (!field.getName().equals(parts[1]) || !Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                return type.cast(field.get(null));
            }
            for (Method method : owner.getDeclaredMethods()) {
                if (!method.getName().equals(parts[1]) || method.isSynthetic()) continue;
                method.setAccessible(true);
                MethodHandle handle = MethodHandles.lookup().unreflect(method);
                if (!Modifier.isStatic(method.getModifiers())) handle = handle.bindTo(make(owner));
                return MethodHandleProxies.asInterfaceInstance(type, handle);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            throw new LanguageAdapterException("Could not start " + value, e);
        }
        throw new LanguageAdapterException("There is no " + value);
    }

    private static Object make(Class<?> type) throws ReflectiveOperationException {
        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }
}
