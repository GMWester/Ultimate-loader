package net.minecraft.commands.suggestions;

import com.mojang.brigadier.suggestion.SuggestionProvider;

/** A sketch. */
public interface CustomSuggestion {
    final class BrigadierWrapper<T> implements SuggestionProvider<T> {
        public BrigadierWrapper(CustomSuggestion suggestion) {}
    }
}
