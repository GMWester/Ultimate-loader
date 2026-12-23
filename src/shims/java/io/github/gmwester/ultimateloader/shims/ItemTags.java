package io.github.gmwester.ultimateloader.shims;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Since 1.20.5 an item has no tag of its own any more. What mods keep there goes into the component meant for it. */
public final class ItemTags {
    private ItemTags() {}

    /** The tag itself and not a copy, since mods change it in place. */
    public static CompoundTag get(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : data.tag;
    }

    public static boolean has(ItemStack stack) {
        CompoundTag tag = get(stack);
        return tag != null && !tag.isEmpty();
    }

    public static void set(ItemStack stack, CompoundTag tag) {
        if (tag == null) stack.remove(DataComponents.CUSTOM_DATA);
        else stack.set(DataComponents.CUSTOM_DATA, new CustomData(tag));
    }

    public static CompoundTag getOrCreate(ItemStack stack) {
        CompoundTag tag = get(stack);
        if (tag == null) set(stack, tag = new CompoundTag());
        return tag;
    }

    public static CompoundTag getElement(ItemStack stack, String key) {
        CompoundTag tag = get(stack);
        Tag element = tag == null ? null : tag.get(key);
        return element instanceof CompoundTag ? (CompoundTag) element : null;
    }

    public static CompoundTag getOrCreateElement(ItemStack stack, String key) {
        CompoundTag element = getElement(stack, key);
        if (element == null) getOrCreate(stack).put(key, element = new CompoundTag());
        return element;
    }

    public static void addElement(ItemStack stack, String key, Tag value) {
        getOrCreate(stack).put(key, value);
    }

    public static ItemStack setName(ItemStack stack, Component name) {
        if (name == null) stack.remove(DataComponents.CUSTOM_NAME);
        else stack.set(DataComponents.CUSTOM_NAME, name);
        return stack;
    }

    public static boolean hasName(ItemStack stack) {
        return stack.has(DataComponents.CUSTOM_NAME);
    }

    public static void resetName(ItemStack stack) {
        stack.remove(DataComponents.CUSTOM_NAME);
    }
}
