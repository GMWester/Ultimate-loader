package io.github.gmwester.ultimateloader.version;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A Minecraft version that can be compared with others, including previews. */
public final class McVersion implements Comparable<McVersion> {
    private static final Pattern NUMBERED = Pattern.compile("([ab]?)(\\d+(?:\\.\\d+)*)(?:_\\d+)?(?:([-+ ])(.*))?");
    private static final Pattern WEEKLY = Pattern.compile("(\\d\\d)w(\\d\\d)([a-z~])?.*");
    private static final Pattern DIGITS = Pattern.compile("\\d+");

    /** Weekly previews, as year * 100 + week, and the release each run of them led to. */
    private static final Object[][] WEEKLY_LEADS_TO = {
            {1249, "1.4.6"}, {1311, "1.5"}, {1326, "1.6.1"}, {1343, "1.7.2"}, {1349, "1.7.4"}, {1434, "1.8"},
            {1607, "1.9"}, {1615, "1.9.3"}, {1621, "1.10"}, {1644, "1.11"}, {1650, "1.11.1"}, {1718, "1.12"},
            {1731, "1.12.1"}, {1822, "1.13"}, {1833, "1.13.1"}, {1914, "1.14"}, {1946, "1.15"}, {2022, "1.16"},
            {2030, "1.16.2"}, {2120, "1.17"}, {2144, "1.18"}, {2207, "1.18.2"}, {2219, "1.19"}, {2224, "1.19.1"},
            {2246, "1.19.3"}, {2307, "1.19.4"}, {2318, "1.20"}, {2335, "1.20.2"}, {2346, "1.20.3"}, {2414, "1.20.5"},
            {2421, "1.21"}, {2440, "1.21.2"}, {2446, "1.21.4"}, {2510, "1.21.5"}, {2521, "1.21.6"}, {2537, "1.21.9"},
            {2599, "1.21.11"},
    };

    private static final int LOWEST = -1;
    private static final int SNAPSHOT = 0;
    private static final int PRE = 1;
    private static final int CANDIDATE = 2;
    private static final int RELEASE = 3;

    private final String text;
    private final int[] numbers;
    private final int stage;
    private final int[] stageNumbers;

    private McVersion(String text, int[] numbers, int stage, int[] stageNumbers) {
        this.text = text;
        this.numbers = trim(numbers);
        this.stage = stage;
        this.stageNumbers = trim(stageNumbers);
    }

    /** Returns null when the text is not a Minecraft version. */
    public static McVersion parse(String text) {
        if (text == null) {
            return null;
        }
        String s = text.trim();
        Matcher weekly = WEEKLY.matcher(s);
        if (weekly.matches()) {
            int year = Integer.parseInt(weekly.group(1));
            int week = Integer.parseInt(weekly.group(2));
            String letter = weekly.group(3);
            int part = letter == null || letter.equals("~") ? 0 : letter.charAt(0) - 'a' + 1;
            return new McVersion(s, numbers(leadsTo(year * 100 + week)), SNAPSHOT, new int[] {year, week, part});
        }
        Matcher m = NUMBERED.matcher(s);
        if (!m.matches()) {
            return null;
        }
        int[] numbers = numbers(m.group(2));
        if (!m.group(1).isEmpty()) {
            // Alpha and beta sort before 1.0.
            int[] early = new int[numbers.length + 2];
            early[1] = m.group(1).equals("b") ? 2 : 1;
            System.arraycopy(numbers, 0, early, 2, numbers.length);
            numbers = early;
        }
        String suffix = m.group(4);
        if (m.group(3) == null || m.group(3).equals("+")) {
            return new McVersion(s, numbers, RELEASE, new int[0]);
        }
        return new McVersion(s, numbers, stage(suffix), suffixNumbers(suffix));
    }

    private static String leadsTo(int yearWeek) {
        for (Object[] row : WEEKLY_LEADS_TO) {
            if (yearWeek <= (Integer) row[0]) {
                return (String) row[1];
            }
        }
        return "26.1";
    }

    private static int stage(String suffix) {
        String s = suffix.toLowerCase(java.util.Locale.ROOT);
        if (s.isEmpty()) return LOWEST;
        if (s.startsWith("rc") || s.startsWith("release candidate")) return CANDIDATE;
        if (s.startsWith("pre") || s.startsWith("beta")) return PRE;
        return SNAPSHOT;
    }

    private static int[] suffixNumbers(String suffix) {
        String[] parts = suffix.split("[.\\-_ ]");
        int[] found = new int[parts.length + 1];
        int count = 0;
        for (String part : parts) {
            Matcher digits = DIGITS.matcher(part);
            if (digits.find()) {
                found[count++] = parse(digits);
            } else if (part.length() == 1 && count > 0) {
                found[count++] = part.charAt(0) - 'a' + 1; // the letter in 24.14.a
            }
        }
        return Arrays.copyOf(found, count);
    }

    private static int parse(Matcher digits) {
        try {
            return Integer.parseInt(digits.group());
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private static int[] numbers(String dotted) {
        String[] parts = dotted.split("\\.");
        int[] numbers = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                numbers[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                numbers[i] = Integer.MAX_VALUE;
            }
        }
        return numbers;
    }

    private static int[] trim(int[] numbers) {
        int length = numbers.length;
        while (length > 0 && numbers[length - 1] == 0) {
            length--;
        }
        return Arrays.copyOf(numbers, length);
    }

    public boolean isRelease() {
        return stage == RELEASE;
    }

    public boolean atLeast(String other) {
        return compareTo(parse(other)) >= 0;
    }

    public boolean before(String other) {
        return compareTo(parse(other)) < 0;
    }

    /** The version with one of its numbers raised and the rest dropped: 1.20.1 at place 1 gives 1.21. */
    McVersion raised(int place) {
        int[] raised = Arrays.copyOf(numbers, place + 1);
        raised[place]++;
        StringBuilder name = new StringBuilder();
        for (int n : raised) {
            name.append(name.length() == 0 ? "" : ".").append(n);
        }
        return new McVersion(name.toString(), raised, LOWEST, new int[0]);
    }

    /** The same numbers, sorting before every preview of that version. */
    McVersion floor() {
        return new McVersion(text, numbers, LOWEST, new int[0]);
    }

    @Override
    public int compareTo(McVersion other) {
        int byNumbers = compare(numbers, other.numbers);
        if (byNumbers != 0) return byNumbers;
        if (stage != other.stage) return Integer.compare(stage, other.stage);
        return compare(stageNumbers, other.stageNumbers);
    }

    private static int compare(int[] a, int[] b) {
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int result = Integer.compare(i < a.length ? a[i] : 0, i < b.length ? b[i] : 0);
            if (result != 0) return result;
        }
        return 0;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof McVersion && compareTo((McVersion) other) == 0;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * Arrays.hashCode(numbers) + stage) + Arrays.hashCode(stageNumbers);
    }

    @Override
    public String toString() {
        return text;
    }
}
