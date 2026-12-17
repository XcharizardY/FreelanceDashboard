package com.said.freelance.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.OptionalDouble;

/**
 * Single source of truth for turning money into text and text into money.
 *
 * <p>The app used to call {@code Double.parseDouble} after deleting every
 * comma, which turns a comma-decimal amount like {@code 500,50} into
 * {@code 50050}. It also formatted with the machine's default locale, so a
 * German desktop displayed {@code 1.234,56} while the parser expected a dot.
 * Everything now goes through this class with a fixed display locale and a
 * small, explicitly documented input grammar.</p>
 */
public final class Money {

    /** Display locale is fixed so the same database renders the same everywhere. */
    private static final Locale DISPLAY_LOCALE = Locale.US;

    /**
     * Upper bound for parsed amounts. Invoices and individual platform rows
     * above this are much more likely to be a typo than real money, and
     * rejecting them centrally keeps every entry point consistent.
     */
    public static final double MAX_AMOUNT = 100_000_000d;

    private Money() {}

    /** Rounds to whole cents, using normal financial half-up rounding. */
    public static double round(double amount) {
        if (!Double.isFinite(amount)) return 0;
        return BigDecimal.valueOf(amount)
            .setScale(2, RoundingMode.HALF_UP)
            .doubleValue();
    }

    /** Formats {@code 1234.5} as {@code $1,234.50} on every machine. */
    public static String format(double amount) {
        NumberFormat format = NumberFormat.getCurrencyInstance(DISPLAY_LOCALE);
        return format.format(round(amount));
    }

    /** Formats {@code 1234.5} as {@code $1,234.50} or {@code €1,234.50}. */
    public static String format(double amount, String currency) {
        if (currency == null || currency.isBlank()) currency = "USD";
        String symbol = switch (currency.toUpperCase(Locale.ROOT)) {
            case "USD" -> "$";
            case "EUR" -> "€";
            case "GBP" -> "£";
            case "CAD" -> "CA$";
            case "AUD" -> "A$";
            default -> currency.toUpperCase(Locale.ROOT) + " ";
        };
        NumberFormat format = NumberFormat.getNumberInstance(DISPLAY_LOCALE);
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return symbol + format.format(round(amount));
    }

    /** Formats hours without losing sub-minute sessions: {@code 0.01 h} instead of {@code 00:00}. */
    public static String formatHours(double hours) {
        return String.format(DISPLAY_LOCALE, "%.2f h", hours);
    }

    /**
     * Parses a user-entered amount. Returns empty instead of a silent zero so
     * callers can explain the problem.
     *
     * <p>Accepted: {@code 500}, {@code 500.50}, {@code 500,50} (comma decimal),
     * {@code $1,234.56}, {@code 1.234,56} (European grouping + decimal).
     * A single comma with exactly three trailing digits is treated as a
     * thousands separator, except when the integer part is all zeros:
     * {@code 0,500} is {@code 0.5}, not {@code 500}. A single dot is always a
     * decimal point. Amounts above {@link #MAX_AMOUNT} are rejected.</p>
     */
    public static OptionalDouble parse(String text) {
        if (text == null) return OptionalDouble.empty();

        String cleaned = text.trim()
            .replace("\u00A0", "")
            .replace(" ", "")
            .replace("'", "")
            .replace("$", "")
            .replace("€", "")
            .replace("£", "");
        if (cleaned.isEmpty()) return OptionalDouble.empty();

        boolean negative = cleaned.startsWith("-");
        if (negative) {
            cleaned = cleaned.substring(1);
        } else if (cleaned.startsWith("+")) {
            cleaned = cleaned.substring(1);
        }

        int lastComma = cleaned.lastIndexOf(',');
        int lastDot = cleaned.lastIndexOf('.');

        String normalized;
        if (lastComma >= 0 && lastDot >= 0) {
            // Both present: whichever comes last is the decimal separator.
            char decimal = lastComma > lastDot ? ',' : '.';
            char grouping = decimal == ',' ? '.' : ',';
            normalized = cleaned.replace(String.valueOf(grouping), "")
                               .replace(decimal, '.');
        } else if (lastComma >= 0) {
            int digitsAfter = cleaned.length() - lastComma - 1;
            String integerPart = cleaned.substring(0, lastComma);
            if (!integerPart.isEmpty() && integerPart.matches("0+")) {
                // "0,500" is a decimal fraction (0.5), not $500. A leading
                // zero makes the comma-decimal interpretation unambiguous.
                normalized = "0." + cleaned.substring(lastComma + 1);
            } else if (digitsAfter == 3 && cleaned.indexOf(',') == lastComma && lastComma > 0) {
                normalized = cleaned.replace(",", "");
            } else {
                normalized = cleaned.replace(',', '.');
            }
        } else {
            normalized = cleaned;
        }

        if (!normalized.matches("\\d+(\\.\\d+)?")) {
            return OptionalDouble.empty();
        }

        try {
            double value = Double.parseDouble(normalized);
            if (!Double.isFinite(value) || value > MAX_AMOUNT) return OptionalDouble.empty();
            return OptionalDouble.of(negative ? -value : value);
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }

    /**
     * A parsed money value plus the currency it was written in. The currency
     * always comes from the token next to the amount, never from the whole
     * document, so a euro processing fee cannot relabel a dollar payment.
     */
    public record ParsedAmount(double amount, String currency) {}
}
