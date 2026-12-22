package io.github.gmwester.ultimateloader.version;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** The Minecraft versions a mod says it works with. */
public final class VersionRange {
    /** A mod that says nothing useful about versions. */
    public static final VersionRange UNKNOWN = new VersionRange("unknown", Collections.<Span>emptyList(), true);

    private final String text;
    private final List<Span> spans;
    private final boolean unknown;

    private VersionRange(String text, List<Span> spans, boolean unknown) {
        this.text = text;
        this.spans = spans;
        this.unknown = unknown;
    }

    /** One unbroken stretch of versions. A null end is open. */
    private static final class Span {
        McVersion low;
        McVersion high;
        boolean lowIncluded = true;
        boolean highIncluded = true;

        void raiseLow(McVersion version, boolean included) {
            int c = low == null ? 1 : version.compareTo(low);
            if (c > 0 || c == 0 && !included) {
                low = version;
                lowIncluded = included;
            }
        }

        void dropHigh(McVersion version, boolean included) {
            int c = high == null ? -1 : version.compareTo(high);
            if (c < 0 || c == 0 && !included) {
                high = version;
                highIncluded = included;
            }
        }

        boolean contains(McVersion v) {
            if (low != null) {
                int c = v.compareTo(low);
                if (c < 0 || c == 0 && !lowIncluded) return false;
            }
            if (high != null) {
                int c = v.compareTo(high);
                if (c > 0 || c == 0 && !highIncluded) return false;
            }
            return true;
        }
    }

    /** Fabric's form: a text such as {@code >=1.16.2 <1.17}, or a list of them where any may match. */
    public static VersionRange fabric(Object spec) {
        return predicates(spec, false);
    }

    /** Quilt's form. It reads a bare version as "this one or later, up to the next major version". */
    public static VersionRange quilt(Object spec) {
        return predicates(spec, true);
    }

    private static VersionRange predicates(Object spec, boolean bareMeansOrLater) {
        List<Span> spans = new ArrayList<>();
        Collection<?> options = spec instanceof Collection ? (Collection<?>) spec : Collections.singletonList(spec);
        for (Object option : options) {
            if (!(option instanceof String)) {
                return UNKNOWN;
            }
            Span span = new Span();
            for (String term : ((String) option).trim().split("[\\s,]+")) {
                if (!apply(span, term, bareMeansOrLater)) {
                    return UNKNOWN;
                }
            }
            spans.add(span);
        }
        return spans.isEmpty() ? UNKNOWN : new VersionRange(describe(options), spans, false);
    }

    private static boolean apply(Span span, String term, boolean bareMeansOrLater) {
        if (term.equals("*")) {
            return true;
        }
        int start = 0;
        while (start < term.length() && "<>=~^".indexOf(term.charAt(start)) >= 0) {
            start++;
        }
        String operator = term.substring(0, start);
        String version = term.substring(start);
        if (version.matches("\\d+(\\.\\d+)*\\.[xX*](\\.[xX*])*")) {
            McVersion base = McVersion.parse(version.replaceAll("(\\.[xX*])+$", ""));
            int place = version.replaceAll("(\\.[xX*])+$", "").split("\\.").length - 1;
            span.raiseLow(base.floor(), true);
            span.dropHigh(base.raised(place), false);
            return true;
        }
        McVersion v = McVersion.parse(version);
        if (v == null) {
            return false;
        }
        switch (operator) {
            case ">=": span.raiseLow(v, true); return true;
            case ">": span.raiseLow(v, false); return true;
            case "<=": span.dropHigh(v, true); return true;
            case "<": span.dropHigh(v.isRelease() ? v.floor() : v, false); return true;
            case "~":
                span.raiseLow(v, true);
                span.dropHigh(v.raised(1), false);
                return true;
            case "^":
                span.raiseLow(v, true);
                span.dropHigh(v.raised(0), false);
                return true;
            case "":
                if (bareMeansOrLater) {
                    return apply(span, "^" + version, false);
                }
                span.raiseLow(v, true);
                span.dropHigh(v, true);
                return true;
            case "=":
                span.raiseLow(v, true);
                span.dropHigh(v, true);
                return true;
            default:
                return false;
        }
    }

    /** Maven's form, used by Forge and NeoForge: {@code [1.20.1,1.21)}. */
    public static VersionRange maven(String spec) {
        if (spec == null || spec.trim().isEmpty()) {
            return UNKNOWN;
        }
        String s = spec.replaceAll("\\s+", "");
        List<Span> spans = new ArrayList<>();
        if (s.equals("*")) {
            spans.add(new Span());
            return new VersionRange(spec, spans, false);
        }
        if (s.charAt(0) != '[' && s.charAt(0) != '(') {
            McVersion v = McVersion.parse(s);
            if (v == null) return UNKNOWN;
            Span span = new Span();
            span.raiseLow(v, true);
            spans.add(span);
            return new VersionRange(spec, spans, false);
        }
        int at = 0;
        while (at < s.length()) {
            int end = at + 1;
            while (end < s.length() && s.charAt(end) != ']' && s.charAt(end) != ')') end++;
            if (end >= s.length() || s.charAt(at) != '[' && s.charAt(at) != '(') return UNKNOWN;
            String inner = s.substring(at + 1, end);
            Span span = new Span();
            int comma = inner.indexOf(',');
            String low = comma < 0 ? inner : inner.substring(0, comma);
            String high = comma < 0 ? inner : inner.substring(comma + 1);
            if (!low.isEmpty()) {
                McVersion v = McVersion.parse(low);
                if (v == null) return UNKNOWN;
                span.raiseLow(v, s.charAt(at) == '[');
            }
            if (!high.isEmpty()) {
                McVersion v = McVersion.parse(high);
                if (v == null) return UNKNOWN;
                boolean included = s.charAt(end) == ']';
                span.dropHigh(included || !v.isRelease() ? v : v.floor(), included);
            }
            spans.add(span);
            at = end + 1;
            if (at < s.length() && s.charAt(at) == ',') at++;
        }
        return new VersionRange(spec, spans, false);
    }

    public boolean contains(McVersion version) {
        if (unknown) return true;
        for (Span span : spans) {
            if (span.contains(version)) return true;
        }
        return false;
    }

    /** True when the mod did not say, or said it in a way nobody can read. */
    public boolean isUnknown() {
        return unknown;
    }

    /** The known releases in this range, oldest first. */
    public List<McVersion> releases() {
        List<McVersion> found = new ArrayList<>();
        for (McVersion release : Releases.all()) {
            if (contains(release)) found.add(release);
        }
        return found;
    }

    private static String describe(Collection<?> options) {
        StringBuilder text = new StringBuilder();
        for (Object option : options) {
            text.append(text.length() == 0 ? "" : " or ").append(option);
        }
        return text.toString();
    }

    @Override
    public String toString() {
        return text;
    }
}
