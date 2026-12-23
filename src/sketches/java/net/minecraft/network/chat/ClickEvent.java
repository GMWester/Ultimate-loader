package net.minecraft.network.chat;

import java.net.URI;

/** A sketch, as it is since 1.21.5. */
public interface ClickEvent {
    /** A sketch. */
    enum Action { }

    /** A sketch. */
    final class RunCommand implements ClickEvent {
        public RunCommand(String command) { throw new AssertionError(); }
    }

    /** A sketch. */
    final class SuggestCommand implements ClickEvent {
        public SuggestCommand(String command) { throw new AssertionError(); }
    }

    /** A sketch. */
    final class CopyToClipboard implements ClickEvent {
        public CopyToClipboard(String text) { throw new AssertionError(); }
    }

    /** A sketch. */
    final class OpenFile implements ClickEvent {
        public OpenFile(String path) { throw new AssertionError(); }
    }

    /** A sketch. */
    final class ChangePage implements ClickEvent {
        public ChangePage(int page) { throw new AssertionError(); }
    }

    /** A sketch. */
    final class OpenUrl implements ClickEvent {
        public OpenUrl(URI address) { throw new AssertionError(); }
    }
}
