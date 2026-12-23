package net.fabricmc.loader.impl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.fabricmc.loader.api.ObjectShare;

/** Lets mods leave objects for each other without knowing each other. */
final class ObjectShareImpl implements ObjectShare {
    private final Map<String, Object> values = new HashMap<>();
    private final Map<String, List<BiConsumer<String, Object>>> waiting = new HashMap<>();

    @Override
    public synchronized Object get(String key) {
        return values.get(key);
    }

    @Override
    public Object put(String key, Object value) {
        List<BiConsumer<String, Object>> ready;
        Object before;
        synchronized (this) {
            before = values.put(key, value);
            ready = waiting.remove(key);
        }
        if (ready != null) {
            for (BiConsumer<String, Object> consumer : ready) consumer.accept(key, value);
        }
        return before;
    }

    @Override
    public Object putIfAbsent(String key, Object value) {
        Object before = get(key);
        return before != null ? before : put(key, value);
    }

    @Override
    public synchronized Object remove(String key) {
        return values.remove(key);
    }

    @Override
    public void whenAvailable(String key, BiConsumer<String, Object> consumer) {
        Object value;
        synchronized (this) {
            value = values.get(key);
            if (value == null) waiting.computeIfAbsent(key, k -> new ArrayList<>()).add(consumer);
        }
        if (value != null) consumer.accept(key, value);
    }
}
