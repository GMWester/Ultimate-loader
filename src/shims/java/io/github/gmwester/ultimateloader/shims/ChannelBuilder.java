package io.github.gmwester.ultimateloader.shims;

import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/** Where Forge's mods got their {@link SimpleChannel} from. */
public final class ChannelBuilder {
    /** What Forge's versions of a channel were when the other side had none, or was not modded at all. */
    public static final String ABSENT = "ABSENT";
    public static final String ACCEPTVANILLA = "ALLOWVANILLA";

    private final ResourceLocation name;
    private Supplier<String> version = () -> "1";

    private ChannelBuilder(ResourceLocation name) {
        this.name = name;
    }

    public static SimpleChannel newSimpleChannel(ResourceLocation name, Supplier<String> version, Predicate<String> client, Predicate<String> server) {
        return new SimpleChannel(name, version.get());
    }

    public static EventChannel newEventChannel(ResourceLocation name, Supplier<String> version, Predicate<String> client, Predicate<String> server) {
        return new EventChannel(name, version.get());
    }

    public static Predicate<String> acceptMissingOr(String version) {
        return acceptMissingOr(Predicate.isEqual(version));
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

    public EventChannel eventNetworkChannel() {
        return new EventChannel(name, version.get());
    }

    public SimpleChannel simpleChannel() {
        return new SimpleChannel(name, version.get());
    }
}
