package io.github.gmwester.ultimateloader.shims;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;

/** Data tags as they were before 1.21.5, when what is missing began to come back as an empty box and no longer as a plain value. */
public final class Nbt {
    private static final int ANY_NUMBER = 99;

    private Nbt() {}

    public static boolean contains(CompoundTag tag, String key, int type) {
        Tag value = tag.get(key);
        return value != null && (type == ANY_NUMBER ? value instanceof NumericTag : value.getId() == type);
    }

    public static String getString(CompoundTag tag, String key) {
        return tag.getStringOr(key, "");
    }

    public static String getString(ListTag tag, int index) {
        return tag.getStringOr(index, "");
    }

    public static void putId(CompoundTag tag, String key, UUID id) {
        tag.store(key, UUIDUtil.CODEC, id);
    }

    public static UUID getId(CompoundTag tag, String key) {
        return tag.read(key, UUIDUtil.CODEC).orElse(null);
    }

    public static boolean hasId(CompoundTag tag, String key) {
        return tag.read(key, UUIDUtil.CODEC).isPresent();
    }
}
