package net.fabricmc.loader.impl;

import io.github.gmwester.ultimateloader.bridge.BridgeMod;
import io.github.gmwester.ultimateloader.bridge.FabricMods;
import io.github.gmwester.ultimateloader.bridge.Names;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.ObjectShare;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;

/**
 * Fabric's API leads mods to a class of this name. Fabric's own one starts the game. This one, which
 * takes its place under Forge and NeoForge, only knows about the Fabric mods that were brought over.
 */
public final class FabricLoaderImpl extends FabricLoader {
    public static final FabricLoaderImpl INSTANCE = InitHelper.get();

    private final FabricMods mods = new FabricMods();
    private final ObjectShare share = new ObjectShareImpl();

    private FabricLoaderImpl() {}

    /** The class above this one asks for the instance before this one is ready, and does so by this name. */
    public static final class InitHelper {
        private static FabricLoaderImpl instance;

        private InitHelper() {}

        public static FabricLoaderImpl get() {
            if (instance == null) instance = new FabricLoaderImpl();
            return instance;
        }
    }

    @Override
    public <T> List<T> getEntrypoints(String key, Class<T> type) {
        List<T> entries = new ArrayList<>();
        for (EntrypointContainer<T> container : getEntrypointContainers(key, type)) entries.add(container.getEntrypoint());
        return entries;
    }

    @Override
    public <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
        return mods.entrypoints(key, type);
    }

    public <T> void invokeEntrypoints(String key, Class<T> type, Consumer<? super T> invoker) {
        for (EntrypointContainer<T> container : getEntrypointContainers(key, type)) invoker.accept(container.getEntrypoint());
    }

    public ObjectShare getObjectShare() {
        return share;
    }

    @Override
    public MappingResolver getMappingResolver() {
        return Names.INSTANCE;
    }

    @Override
    public Optional<ModContainer> getModContainer(String id) {
        return Optional.ofNullable(mods.find(id));
    }

    @Override
    public Collection<ModContainer> getAllMods() {
        return Collections.<ModContainer>unmodifiableCollection(mods.all());
    }

    @Override
    public boolean isModLoaded(String id) {
        return mods.find(id) != null || FabricMods.isHostMod(id);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return false;
    }

    @Override
    public EnvType getEnvironmentType() {
        return FabricMods.isClient() ? EnvType.CLIENT : EnvType.SERVER;
    }

    public String getRawGameVersion() {
        return System.getProperty("ultimateloader.game", "");
    }

    @Override
    @Deprecated
    public Object getGameInstance() {
        return null;
    }

    @Override
    public Path getGameDir() {
        return FabricMods.gameDir();
    }

    @Override
    @Deprecated
    public File getGameDirectory() {
        return getGameDir().toFile();
    }

    @Override
    public Path getConfigDir() {
        return FabricMods.configDir();
    }

    @Override
    @Deprecated
    public File getConfigDirectory() {
        return getConfigDir().toFile();
    }

    protected Path getModsDirectory0() {
        return getGameDir().resolve("mods");
    }

    @Override
    public String[] getLaunchArguments(boolean sanitize) {
        return new String[0];
    }

    /** Some mods reach for this through the class itself. */
    public Collection<BridgeMod> getModsInternal() {
        return mods.all();
    }
}
