package io.github.gmwester.ultimateloader.shims;

import java.net.URI;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

/** What happens when a player clicks on a text, or points at it. Since 1.21.5 there is a class for each kind. */
public final class ChatEvents {
    private ChatEvents() {}

    public static ClickEvent click(ClickEvent.Action action, String value) {
        switch (((Enum<?>) (Object) action).name()) {
            case "OPEN_URL": return new ClickEvent.OpenUrl(URI.create(value));
            case "OPEN_FILE": return new ClickEvent.OpenFile(value);
            case "RUN_COMMAND": return new ClickEvent.RunCommand(value);
            case "CHANGE_PAGE": return new ClickEvent.ChangePage(Integer.parseInt(value));
            case "COPY_TO_CLIPBOARD": return new ClickEvent.CopyToClipboard(value);
            default: return new ClickEvent.SuggestCommand(value);
        }
    }

    /** Items and entities are described in another way now, so only texts are shown. */
    public static HoverEvent hover(Object value) {
        return value instanceof Component ? new HoverEvent.ShowText((Component) value) : null;
    }
}
