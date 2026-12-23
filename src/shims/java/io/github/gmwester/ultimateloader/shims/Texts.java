package io.github.gmwester.ultimateloader.shims;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;

/** Texts as JSON, after the class that did it was taken out of the game. */
public final class Texts {
    private Texts() {}

    public static JsonElement toTree(Component text, HolderLookup.Provider registries) {
        return ComponentSerialization.CODEC.encodeStart(registries.createSerializationContext(JsonOps.INSTANCE), text).result().orElse(null);
    }

    public static String toJson(Component text, HolderLookup.Provider registries) {
        return String.valueOf(toTree(text, registries));
    }

    public static MutableComponent fromTree(JsonElement json, HolderLookup.Provider registries) {
        Component text = ComponentSerialization.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json).result().orElse(null);
        return text instanceof MutableComponent ? (MutableComponent) text : null;
    }

    public static MutableComponent fromJson(String json, HolderLookup.Provider registries) {
        return fromTree(JsonParser.parseString(json), registries);
    }
}
