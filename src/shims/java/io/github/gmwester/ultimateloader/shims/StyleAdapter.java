package io.github.gmwester.ultimateloader.shims;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.Type;
import net.minecraft.network.chat.Style;

/** The looks of texts inside the JSON files of a mod. The game's own class for it only keeps its name since 1.20.3. */
public final class StyleAdapter implements JsonSerializer<Style>, JsonDeserializer<Style> {
    @Override
    public JsonElement serialize(Style value, Type type, JsonSerializationContext context) {
        return Style.Serializer.CODEC.encodeStart(JsonOps.INSTANCE, value).result().orElse(null);
    }

    @Override
    public Style deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
        return Style.Serializer.CODEC.parse(JsonOps.INSTANCE, json).result().orElse(null);
    }
}
