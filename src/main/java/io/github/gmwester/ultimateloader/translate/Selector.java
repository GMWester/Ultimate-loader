package io.github.gmwester.ultimateloader.translate;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How mixins point at a method or field in writing, such as {@code Lnet/minecraft/Level;tick(I)V}. */
final class Selector {
    private static final Pattern FORM = Pattern.compile(
            "(?:L([\\w/$-]+);|([\\w/$-]+(?:/[\\w$-]+)+)[.;])?([\\w$<>-]+)?([*+]|\\{[\\d,]*\\})?(\\([^)]*\\)\\S+|:\\S+)?");

    /** Null when the text does not say. */
    final String owner;
    final String name;
    /** How many may match, such as {@code *}. Empty most of the time. */
    final String amount;
    /** A method's or field's type, or null. */
    final String desc;
    final boolean field;

    private Selector(String owner, String name, String amount, String desc, boolean field) {
        this.owner = owner;
        this.name = name;
        this.amount = amount;
        this.desc = desc;
        this.field = field;
    }

    /** Returns null for the forms that search by pattern, which can only be left as they are. */
    static Selector parse(String text) {
        String s = text.replaceAll("\\s+", "");
        if (s.isEmpty() || s.charAt(0) == '/' || s.charAt(0) == '@' || s.contains("name=")) return null;
        Matcher m = FORM.matcher(s);
        if (!m.matches() || m.group(3) == null) return null;
        String owner = m.group(1) != null ? m.group(1) : m.group(2);
        String type = m.group(5);
        boolean field = type != null && type.charAt(0) == ':';
        return new Selector(owner, m.group(3), m.group(4) == null ? "" : m.group(4), type == null ? null : field ? type.substring(1) : type, field);
    }

    static String write(String owner, String name, String amount, String desc, boolean field) {
        return (owner == null ? "" : "L" + owner + ";") + name + amount + (desc == null ? "" : (field ? ":" : "") + desc);
    }
}
