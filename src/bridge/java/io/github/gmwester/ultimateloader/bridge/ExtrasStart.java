package io.github.gmwester.ultimateloader.bridge;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Fabric comes with MixinExtras. Where Forge does not, it is brought along and has to be switched on before any mixin is read. */
public final class ExtrasStart implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
        try {
            Class.forName("com.llamalad7.mixinextras.MixinExtrasBootstrap", true, ExtrasStart.class.getClassLoader()).getMethod("init").invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            FabricStart.say("MixinExtras could not be started: " + e);
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
