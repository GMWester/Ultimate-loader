package io.github.gmwester.ultimateloader.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads the TOML files Forge and NeoForge mods describe themselves with. */
public final class Toml {
    private final String text;
    private int at;

    private Toml(String text) {
        this.text = text;
    }

    public static Map<String, Object> parse(String text) {
        String clean = text.replace("\r\n", "\n");
        return new Toml(clean.startsWith("\ufeff") ? clean.substring(1) : clean).document();
    }

    private Map<String, Object> document() {
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> table = root;
        for (skip(true); at < text.length(); skip(true)) {
            if (text.startsWith("[[", at)) {
                at += 2;
                List<String> path = key();
                expect("]]");
                Map<String, Object> owner = open(root, path.subList(0, path.size() - 1));
                String last = path.get(path.size() - 1);
                Object list = owner.get(last);
                if (!(list instanceof List)) {
                    list = new ArrayList<>();
                    owner.put(last, list);
                }
                table = new LinkedHashMap<>();
                add(list, table);
            } else if (text.charAt(at) == '[') {
                at++;
                List<String> path = key();
                expect("]");
                table = open(root, path);
            } else {
                assign(table);
            }
            skip(false);
            if (at < text.length() && text.charAt(at) != '\n') {
                throw broken("there is something left over on this line");
            }
        }
        return root;
    }

    @SuppressWarnings("unchecked")
    private static void add(Object list, Object item) {
        ((List<Object>) list).add(item);
    }

    private void assign(Map<String, Object> table) {
        List<String> path = key();
        expect("=");
        skip(false);
        open(table, path.subList(0, path.size() - 1)).put(path.get(path.size() - 1), value());
    }

    /** Follows a dotted path, creating tables on the way. A list on the path means its last entry. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> open(Map<String, Object> from, List<String> path) {
        Map<String, Object> table = from;
        for (String part : path) {
            Object next = table.get(part);
            if (next instanceof List && !((List<?>) next).isEmpty()) {
                next = ((List<?>) next).get(((List<?>) next).size() - 1);
            }
            if (!(next instanceof Map)) {
                next = new LinkedHashMap<String, Object>();
                table.put(part, next);
            }
            table = (Map<String, Object>) next;
        }
        return table;
    }

    private List<String> key() {
        List<String> parts = new ArrayList<>();
        while (true) {
            skip(false);
            char c = next();
            if (c == '"' || c == '\'') {
                parts.add(string(c));
            } else {
                int start = at;
                while (at < text.length() && (Character.isLetterOrDigit(text.charAt(at)) || "_-+$".indexOf(text.charAt(at)) >= 0)) at++;
                if (start == at) throw broken("a name is missing");
                parts.add(text.substring(start, at));
            }
            skip(false);
            if (at >= text.length() || text.charAt(at) != '.') return parts;
            at++;
        }
    }

    private Object value() {
        char c = next();
        if (c == '"' || c == '\'') return string(c);
        if (c == '[') {
            at++;
            List<Object> list = new ArrayList<>();
            for (skip(true); next() != ']'; skip(true)) {
                list.add(value());
                skip(true);
                if (next() == ',') at++;
                else if (next() != ']') throw broken("a comma or ] is missing");
            }
            at++;
            return list;
        }
        if (c == '{') {
            at++;
            Map<String, Object> table = new LinkedHashMap<>();
            for (skip(true); next() != '}'; skip(true)) {
                assign(table);
                skip(true);
                if (next() == ',') at++;
                else if (next() != '}') throw broken("a comma or } is missing");
            }
            at++;
            return table;
        }
        int start = at;
        while (at < text.length() && ",]}#\n".indexOf(text.charAt(at)) < 0) at++;
        String word = text.substring(start, at).trim();
        if (word.equals("true")) return Boolean.TRUE;
        if (word.equals("false")) return Boolean.FALSE;
        String plain = word.replace("_", "");
        if (plain.matches("[-+]?\\d{1,18}")) return Long.valueOf(plain.startsWith("+") ? plain.substring(1) : plain);
        if (plain.matches("[-+]?\\d+(\\.\\d+)?([eE][-+]?\\d+)?")) return Double.valueOf(plain);
        if (word.isEmpty()) throw broken("a value is missing");
        return word; // dates and unquoted words: nothing here needs them as more than text
    }

    private String string(char quote) {
        String triple = "" + quote + quote + quote;
        boolean many = text.startsWith(triple, at);
        int start = at;
        at += many ? 3 : 1;
        if (many && at < text.length() && text.charAt(at) == '\n') at++;
        StringBuilder out = new StringBuilder();
        while (true) {
            if (at >= text.length() || !many && text.charAt(at) == '\n') {
                at = start;
                throw broken("a quote is never closed");
            }
            if (many ? text.startsWith(triple, at) : text.charAt(at) == quote) {
                at += many ? 3 : 1;
                // Up to two quotes may sit right before the closing three.
                while (many && at < text.length() && text.charAt(at) == quote) {
                    out.append(quote);
                    at++;
                }
                return out.toString();
            }
            char c = text.charAt(at++);
            if (c != '\\' || quote == '\'') {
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
                case 'U':
                    int length = e == 'u' ? 4 : 8;
                    try {
                        out.appendCodePoint(Integer.parseInt(text.substring(at, at + length), 16));
                    } catch (RuntimeException x) {
                        throw broken("a \\u code is wrong");
                    }
                    at += length;
                    break;
                case '\n':
                case ' ':
                case '\t':
                    while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
                    break;
                default: out.append(e);
            }
        }
    }

    private void expect(String what) {
        skip(false);
        if (!text.startsWith(what, at)) throw broken("\"" + what + "\" is missing");
        at += what.length();
    }

    private char next() {
        if (at >= text.length()) throw broken("the text ends too early");
        return text.charAt(at);
    }

    private void skip(boolean lines) {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\ufeff' || lines && c == '\n') {
                at++;
            } else if (c == '#') {
                while (at < text.length() && text.charAt(at) != '\n') at++;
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
}
