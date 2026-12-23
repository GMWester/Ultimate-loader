package net.neoforged.bus.api;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** A sketch. */
@Retention(RetentionPolicy.RUNTIME)
public @interface SubscribeEvent {
    EventPriority priority() default EventPriority.NORMAL;

    boolean receiveCanceled() default false;
}
