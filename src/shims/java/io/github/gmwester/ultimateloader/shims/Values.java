package io.github.gmwester.ultimateloader.shims;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Since 1.21.6 blocks and entities write into something that hides the tag behind it. Mods get the tag itself. */
public final class Values {
    private Values() {}

    public static CompoundTag tag(ValueOutput output) {
        return output instanceof TagValueOutput ? ((TagValueOutput) output).output : new CompoundTag();
    }

    public static CompoundTag tag(ValueInput input) {
        return input instanceof TagValueInput ? ((TagValueInput) input).input : new CompoundTag();
    }
}
