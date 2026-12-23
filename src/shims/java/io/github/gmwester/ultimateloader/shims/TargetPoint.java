package io.github.gmwester.ultimateloader.shims;

import java.util.function.Supplier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** A place, for packets to everyone near it. */
public final class TargetPoint {
    final ServerPlayer excluded;
    final double x;
    final double y;
    final double z;
    final double radius;
    final ResourceKey<Level> level;

    public TargetPoint(ServerPlayer excluded, double x, double y, double z, double radius, ResourceKey<Level> level) {
        this.excluded = excluded;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.level = level;
    }

    public TargetPoint(double x, double y, double z, double radius, ResourceKey<Level> level) {
        this(null, x, y, z, radius, level);
    }

    public static Supplier<TargetPoint> p(double x, double y, double z, double radius, ResourceKey<Level> level) {
        TargetPoint point = new TargetPoint(x, y, z, radius, level);
        return () -> point;
    }
}
