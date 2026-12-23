package net.minecraft.nbt;

import com.mojang.serialization.Codec;
import java.util.Optional;

/** A sketch. */
public class CompoundTag implements Tag {
    public static final Codec<CompoundTag> CODEC = null;

    public Tag get(String key) { throw new AssertionError(); }

    public Tag put(String key, Tag value) { throw new AssertionError(); }

    public CompoundTag merge(CompoundTag other) { throw new AssertionError(); }

    public byte getId() { throw new AssertionError(); }

    public <T> void store(String key, Codec<T> codec, T value) { throw new AssertionError(); }

    public <T> Optional<T> read(String key, Codec<T> codec) { throw new AssertionError(); }

    public String getStringOr(String key, String otherwise) { throw new AssertionError(); }

    public boolean isEmpty() { throw new AssertionError(); }
}
