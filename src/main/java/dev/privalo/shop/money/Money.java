package dev.privalo.shop.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Amounts are whole cents in a long: no rounding errors when adding. {@link #MAX} is still exact as a double. */
public final class Money {

    public static final long MAX = 9_000_000_000_000_000L;
    private static final String[] SUFFIXES = {"", "k", "M", "B", "T"};

    private static volatile String symbol = "$";
    private static volatile boolean before = true;

    private Money() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    public static void style(String text, boolean symbolBefore) {
        symbol = text;
        before = symbolBefore;
    }

    /** Cents of an amount received from another plugin; -1 when it is negative, not a number or too big. */
    public static long cents(double amount) {
        if (!Double.isFinite(amount) || amount < 0 || amount > MAX / 100.0) {
            return -1;
        }
        return BigDecimal.valueOf(amount).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    public static double toDouble(long cents) {
        return cents / 100.0;
    }

    /** "1500", "1.5k", "2,5M", "1b". -1 when it is not a valid positive amount. */
    public static long parse(String text) {
        String value = text.trim().toLowerCase(Locale.ROOT).replace(',', '.').replace("$", "").replace("_", "");
        if (value.isEmpty()) {
            return -1;
        }
        int power = "kmbt".indexOf(value.charAt(value.length() - 1)) + 1;
        if (power > 0) {
            value = value.substring(0, value.length() - 1);
        }
        if (!value.matches("\\d{1,15}(\\.\\d{1,6})?")) {
            return -1;
        }
        BigDecimal cents = new BigDecimal(value).movePointRight(power * 3 + 2).setScale(0, RoundingMode.DOWN);
        return cents.compareTo(BigDecimal.valueOf(MAX)) > 0 ? -1 : cents.longValue();
    }

    /** {@code price × amount}, or -1 when it does not fit. */
    public static long times(long price, long amount) {
        long high = Math.multiplyHigh(price, amount);
        long result = price * amount;
        return high != 0 || result < 0 || result > MAX ? -1 : result;
    }

    public static long percent(long cents, double percent) {
        return BigDecimal.valueOf(cents).multiply(BigDecimal.valueOf(percent)).movePointLeft(2).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    public static String format(long cents) {
        String number = cents % 100 == 0 ? String.format(Locale.US, "%,d", cents / 100)
                : String.format(Locale.US, "%,d.%02d", cents / 100, Math.abs(cents % 100));
        return before ? symbol + number : number + symbol;
    }

    /** "$1.2M", for scoreboards. */
    public static String compact(long cents) {
        double value = cents / 100.0;
        int index = 0;
        while (value >= 1000 && index < SUFFIXES.length - 1) {
            value /= 1000;
            index++;
        }
        String number = BigDecimal.valueOf(value).setScale(index == 0 ? 0 : 1, RoundingMode.DOWN).stripTrailingZeros().toPlainString() + SUFFIXES[index];
        return before ? symbol + number : number + symbol;
    }
}
