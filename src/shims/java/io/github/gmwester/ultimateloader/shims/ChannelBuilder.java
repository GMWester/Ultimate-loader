package io.github.gmwester.ultimateloader.shims;

import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/** Where Forge's mods got their {@link SimpleChannel} from. */
public final class ChannelBuilder {
    private final ResourceLocation name;
    private Supplier<String> version = () -> "1";

    private ChannelBuilder(ResourceLocation name) {
        this.name = name;
    }

    public static SimpleChannel newSimpleChannel(ResourceLocation name, Supplier<String> version, Predicate<String> client, Predicate<String> server) {
        return new SimpleChannel(name, version.get());
    }

    public static Predicate<String> acceptMissingOr(String version) {
        return acceptMissingOr(version::equals);
    }

    public static Predicate<String> acceptMissingOr(Predicate<String> versions) {
        return version -> version.contains("ABSENT") || version.contains("ALLOWVANILLA") || versions.test(version);
    }

    public static ChannelBuilder named(ResourceLocation name) {
        return new ChannelBuilder(name);
    }

    public ChannelBuilder networkProtocolVersion(Supplier<String> version) {
        this.version = version;
        return this;
    }

    public ChannelBuilder clientAcceptedVersions(Predicate<String> versions) {
        return this;
    }

    public ChannelBuilder serverAcceptedVersions(Predicate<String> versions) {
        return this;
    }

    public SimpleChannel simpleChannel() {
        return new SimpleChannel(name, version.get());
    }
}
