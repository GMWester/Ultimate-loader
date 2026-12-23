package io.github.gmwester.ultimateloader.shims;

import net.minecraft.resources.ResourceLocation;

/** The parts of the game's own screen under Forge's names, and what NeoForge calls them. */
public enum VanillaOverlay {
    VIGNETTE("camera_overlays"), SPYGLASS("camera_overlays"), HELMET("camera_overlays"), FROSTBITE("camera_overlays"), PORTAL("camera_overlays"), HOTBAR("hotbar"),
    CROSSHAIR("crosshair"), BOSS_EVENT_PROGRESS("boss_overlay"), PLAYER_HEALTH("player_health"), ARMOR_LEVEL("armor_level"), FOOD_LEVEL("food_level"), AIR_LEVEL("air_level"),
    MOUNT_HEALTH("vehicle_health"), JUMP_BAR("jump_meter"), EXPERIENCE_BAR("experience_bar"), ITEM_NAME("selected_item_name"), SLEEP_FADE("sleep_overlay"), POTION_ICONS("effects"),
    DEBUG_TEXT("debug_overlay"), FPS_GRAPH("debug_overlay"), RECORD_OVERLAY("overlay_message"), TITLE_TEXT("title"), SUBTITLES("subtitle_overlay"), SCOREBOARD("scoreboard_sidebar"),
    CHAT_PANEL("chat"), PLAYER_LIST("tab_list");

    private final String name;

    VanillaOverlay(String name) {
        this.name = name;
    }

    public ResourceLocation id() {
        return Names.of("minecraft", name);
    }

    public NamedOverlay type() {
        return NamedOverlay.of(id());
    }
}
