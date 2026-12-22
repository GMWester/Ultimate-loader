package io.github.gmwester.ultimateloader.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes JSON. Mods ship files with comments, trailing commas and raw line breaks inside
 * texts, and every loader accepts those, so this does too.
 */
public final class Json {
    private static final int DEEPEST = 200;

    private final String text;
    private int at;
    private int depth;

    private Json(String text) {
        this.text = text;
    }

    /** Objects become Map, arrays List, whole numbers Long, others Double. */
    public static Object parse(String text) {
        Json json = new Json(text.startsWith("\ufeff") ? text.substring(1) : text);
        json.skip();
        Object value = json.value();
        json.skip();
        if (json.at < json.text.length()) {
            throw json.broken("something follows the end");
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) {
        Object value = parse(text);
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("expected { at the start");
        }
        return (Map<String, Object>) value;
    }

    private Object value() {
        if (at >= text.length()) throw broken("the text ends too early");
        char c = text.charAt(at);
        if (c == '{') return object();
        if (c == '[') return array();
        if (c == '"' || c == '\'') return string(c);
        int start = at;
        while (at < text.length() && ",:]}/ \t\r\n#".indexOf(text.charAt(at)) < 0) at++;
        String word = text.substring(start, at);
        switch (word) {
            case "true": return Boolean.TRUE;
            case "false": return Boolean.FALSE;
            case "null": return null;
            default:
        }
        try {
            if (word.matches("[-+]?\\d{1,18}")) return Long.valueOf(word.startsWith("+") ? word.substring(1) : word);
            if (word.matches("[-+]?[\\d.].*")) return Double.valueOf(word);
        } catch (NumberFormatException e) {
            // reported below
        }
        at = start;
        throw broken("\"" + word + "\" is not a value");
    }

    private Map<String, Object> object() {
        deeper();
        Map<String, Object> map = new LinkedHashMap<>();
        at++;
        for (skip(); next() != '}'; skip()) {
            char c = text.charAt(at);
            String key;
            if (c == '"' || c == '\'') {
                key = string(c);
            } else {
                int start = at;
                while (at < text.length() && (Character.isLetterOrDigit(text.charAt(at)) || "_-$.".indexOf(text.charAt(at)) >= 0)) at++;
                key = text.substring(start, at);
                if (key.isEmpty()) throw broken("a name is missing");
            }
            skip();
            if (next() != ':') throw broken("a colon is missing after \"" + key + "\"");
            at++;
            skip();
            map.put(key, value());
            skip();
            if (next() == ',') at++;
            else if (next() != '}') throw broken("a comma or } is missing");
        }
        at++;
        depth--;
        return map;
    }

    private List<Object> array() {
        deeper();
        List<Object> list = new ArrayList<>();
        at++;
        for (skip(); next() != ']'; skip()) {
            list.add(value());
            skip();
            if (next() == ',') at++;
            else if (next() != ']') throw broken("a comma or ] is missing");
        }
        at++;
        depth--;
        return list;
    }

    private void deeper() {
        if (++depth > DEEPEST) throw broken("it is nested too deeply");
    }

    private char next() {
        if (at >= text.length()) throw broken("the text ends too early");
        return text.charAt(at);
    }

    private String string(char quote) {
        StringBuilder out = new StringBuilder();
        int start = at++;
        while (true) {
            if (at >= text.length()) {
                at = start;
                throw broken("a quote is never closed");
            }
            char c = text.charAt(at++);
            if (c == quote) return out.toString();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char e = next();
            at++;
            switch (e) {
                case 'n': out.append('\n'); break;
                case 't': out.append('\t'); break;
                case 'r': out.append('\r'); break;
                case 'b': out.append('\b'); break;
                case 'f': out.append('\f'); break;
                case 'u':
                    try {
                        out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                    } catch (RuntimeException x) {
                        throw broken("a \\u code is wrong");
                    }
                    at += 4;
                    break;
                default: out.append(e);
            }
        }
    }

    private void skip() {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c <= ' ' || c == '\u00a0' || c == '\ufeff') {
                at++;
            } else if (c == '#' || text.startsWith("//", at)) {
                while (at < text.length() && text.charAt(at) != '\n') at++;
            } else if (text.startsWith("/*", at)) {
                int end = text.indexOf("*/", at + 2);
                at = end < 0 ? text.length() : end + 2;
            } else {
                return;
            }
        }
    }

    private IllegalArgumentException broken(String what) {
        int line = 1;
        for (int i = 0; i < Math.min(at, text.length()); i++) {
            if (text.charAt(i) == '\n') line++;
        }
        return new IllegalArgumentException("line " + line + ": " + what);
    }

    public static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out, "\n");
        return out.append('\n').toString();
    }

    private static void write(Object value, StringBuilder out, String line) {
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            out.append('{');
            String separator = "";
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                out.append(separator).append(line).append("  ");
                quote(String.valueOf(entry.getKey()), out);
                out.append(": ");
                write(entry.getValue(), out, line + "  ");
                separator = ",";
            }
            out.append(map.isEmpty() ? "" : line).append('}');
        } else if (value instanceof Iterable) {
            out.append('[');
            String separator = "";
            for (Object item : (Iterable<?>) value) {
                out.append(separator).append(line).append("  ");
                write(item, out, line + "  ");
                separator = ",";
            }
            out.append(separator.isEmpty() ? "" : line).append(']');
        } else if (value == null || value instanceof Boolean || value instanceof Number) {
            out.append(value);
        } else {
            quote(value.toString(), out);
        }
    }

    private static void quote(String s, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c == '\n') out.append("\\n");
            else if (c == '\r') out.append("\\r");
            else if (c == '\t') out.append("\\t");
            else if (c < ' ') out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        out.append('"');
    }
}
