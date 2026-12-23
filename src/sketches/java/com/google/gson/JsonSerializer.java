package com.google.gson;

import java.lang.reflect.Type;

/** A sketch. */
public interface JsonSerializer<T> {
    JsonElement serialize(T value, Type type, JsonSerializationContext context);
}
