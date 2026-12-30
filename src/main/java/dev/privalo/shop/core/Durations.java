package dev.privalo.shop.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Durations written as "45s", "30m", "1h30m", "24h", "7d" or a plain number of seconds. */
public final class Durations {

    private static final Pattern PART = Pattern.compile("(\\d+)\\s*([smhdw])");

    private Durations() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /** Seconds, or -1 when the text is not a valid duration. */
    public static long parse(String text) {
        if (text == null) {
            return -1;
        }
        String value = text.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        if (value.isEmpty()) {
            return -1;
        }
        if (value.matches("\\d+")) {
            return Long.parseLong(value);
        }
        if (!value.matches("(\\d+[smhdw])+")) {
            return -1;
        }
        long total = 0;
        Matcher matcher = PART.matcher(value);
        while (matcher.find()) {
            long amount = Long.parseLong(matcher.group(1));
            total += switch (matcher.group(2)) {
                case "m" -> amount * 60;
                case "h" -> amount * 3600;
                case "d" -> amount * 86_400;
                case "w" -> amount * 604_800;
                default -> amount;
            };
        }
        return total;
    }

    /** {@link #parse} with a fallback for missing / invalid values. */
    public static long parse(String text, long fallback) {
        long value = parse(text);
        return value < 0 ? fallback : value;
    }
}
