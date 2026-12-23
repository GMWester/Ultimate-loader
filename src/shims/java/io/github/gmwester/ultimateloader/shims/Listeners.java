package io.github.gmwester.ultimateloader.shims;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;

/**
 * Forge took from an object the listeners it could use, and did not mind the rest, not even when there were none.
 * NeoForge refuses the whole object then, and with it the mod.
 */
public final class Listeners {
    /** What was registered one by one, by the object it came from. */
    private static final Map<Object, List<Consumer<Event>>> BY_HAND = new IdentityHashMap<>();

    private Listeners() {}

    public static void register(IEventBus bus, Object target) {
        boolean statics = target instanceof Class;
        Class<?> type = statics ? (Class<?>) target : target.getClass();
        List<Method> usable = new ArrayList<>();
        for (Method method : type.getMethods()) {
            if (Modifier.isStatic(method.getModifiers()) == statics && !method.isBridge() && wish(type, method) != null && method.getParameterCount() == 1 && Event.class.isAssignableFrom(method.getParameterTypes()[0])) usable.add(method);
        }
        if (usable.isEmpty()) return;
        if (isPlain(type, usable.size())) {
            bus.register(target);
            return;
        }
        List<Consumer<Event>> added = new ArrayList<>();
        for (Method method : usable) added.add(listen(bus, target, method, wish(type, method)));
        synchronized (BY_HAND) {
            BY_HAND.computeIfAbsent(target, t -> new ArrayList<>()).addAll(added);
        }
    }

    public static void unregister(IEventBus bus, Object target) {
        List<Consumer<Event>> added;
        synchronized (BY_HAND) {
            added = BY_HAND.remove(target);
        }
        if (added == null) bus.unregister(target);
        else for (Consumer<Event> listener : added) bus.unregister(listener);
    }

    /** Whether NeoForge would take the object as it is. */
    private static boolean isPlain(Class<?> type, int usable) {
        int own = 0;
        for (Method method : type.getDeclaredMethods()) {
            if (method.isAnnotationPresent(SubscribeEvent.class)) own++;
        }
        if (own != usable) return false;
        for (Class<?> above = type.getSuperclass(); above != null; above = above.getSuperclass()) {
            for (Method method : above.getDeclaredMethods()) {
                if (method.isAnnotationPresent(SubscribeEvent.class)) return false;
            }
        }
        return true;
    }

    /** What a method, or the one it takes the place of, says about how it wants to be called. */
    private static SubscribeEvent wish(Class<?> type, Method method) {
        for (Class<?> above = type; above != null; above = above.getSuperclass()) {
            try {
                SubscribeEvent wish = above.getDeclaredMethod(method.getName(), method.getParameterTypes()).getAnnotation(SubscribeEvent.class);
                if (wish != null) return wish;
            } catch (NoSuchMethodException e) {
                // Not declared there.
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Consumer<Event> listen(IEventBus bus, Object target, Method method, SubscribeEvent wish) {
        MethodHandle handle;
        try {
            method.setAccessible(true);
            handle = MethodHandles.lookup().unreflect(method);
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException(method.toString(), e);
        }
        MethodHandle call = target instanceof Class ? handle : handle.bindTo(target);
        Consumer<Event> listener = event -> {
            try {
                call.invoke(event);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException(e);
            }
        };
        bus.addListener(wish.priority(), wish.receiveCanceled(), (Class<Event>) method.getParameterTypes()[0], listener);
        return listener;
    }
}
