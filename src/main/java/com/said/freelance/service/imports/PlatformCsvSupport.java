package com.said.freelance.service.imports;

import com.said.freelance.model.Platform;
import com.said.freelance.util.Money;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;

/** Shared header, date, money, and idempotency helpers for CSV parsers. */
final class PlatformCsvSupport {

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/M/d", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yy", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MMM d yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)
    );

    private PlatformCsvSupport() {}

    static int require(CsvDocument document, String label, String... aliases) throws CsvFormatException {
        int index = document.indexOf(aliases);
        if (index < 0) {
            throw new CsvFormatException(
                "This CSV is missing the " + label + " column. Detected headers: " +
                    String.join(", ", document.headers()),
                document.headers(), List.of(label));
        }
        return index;
    }

    static int optional(CsvDocument document, String... aliases) {
        return document.indexOf(aliases);
    }

    static String text(CsvDocument document, List<String> row, int index) {
        return clean(document.value(row, index));
    }

    static String clean(String value) {
        if (value == null) return "";
        String cleaned = value.replace("\u00A0", " ").trim();
        return cleaned;
    }

    static String nullable(String value) {
        String cleaned = clean(value);
        return cleaned.isEmpty() ? null : cleaned;
    }

    static Optional<LocalDate> date(String value) {
        String raw = clean(value);
        if (raw.isEmpty()) return Optional.empty();

        // Some exports include a timestamp; the ledger only needs the day.
        // Strip the time from the end rather than cutting at the first space,
        // which would break "Jan 3, 2026 10:00 AM".
        int t = raw.indexOf('T');
        if (t > 0) raw = raw.substring(0, t);
        raw = raw.replaceFirst(
            "[,\\s]+\\d{1,2}:\\d{2}(:\\d{2})?(\\s*[AaPp][Mm])?(\\s*(UTC|GMT|Z|[+-]\\d{2}:?\\d{2}))?$", "");

        // Excel sometimes writes dates as a serial day number.
        if (raw.matches("\\d{5}(\\.0+)?")) {
            try {
                long serial = (long) Double.parseDouble(raw);
                return Optional.of(LocalDate.of(1899, 12, 30).plusDays(serial));
            } catch (NumberFormatException ignored) {
                // fall through to the normal formatters
            }
        }

        for (DateTimeFormatter formatter : DATE_FORMATS) {
            try {
                return Optional.of(LocalDate.parse(raw, formatter));
            } catch (DateTimeParseException ignored) {
                // Try the next format.
            }
        }
        return Optional.empty();
    }

    static OptionalDouble money(String value) {
        String cleaned = clean(value);
        if (cleaned.isEmpty()) return OptionalDouble.empty();

        boolean parenthesized = cleaned.startsWith("(") && cleaned.endsWith(")");
        if (parenthesized) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }
        if (cleaned.endsWith("-") && cleaned.length() > 1) {
            cleaned = "-" + cleaned.substring(0, cleaned.length() - 1);
        }
        cleaned = cleaned.replaceAll("(?i)\\b(USD|EUR|GBP|CAD|AUD)\\b", "").trim();

        OptionalDouble parsed = Money.parse(cleaned);
        if (parsed.isEmpty()) return OptionalDouble.empty();
        return OptionalDouble.of(parenthesized ? -parsed.getAsDouble() : parsed.getAsDouble());
    }

    static String currency(String value) {
        String cleaned = clean(value).toUpperCase(Locale.ROOT);
        if (cleaned.isEmpty()) return "USD";
        if (cleaned.matches("[A-Z]{3}")) return cleaned;
        if (cleaned.contains("$")) return "USD";
        if (cleaned.contains("€")) return "EUR";
        if (cleaned.contains("£")) return "GBP";
        if (cleaned.contains("DOLLAR")) return "USD";
        if (cleaned.contains("EURO")) return "EUR";
        if (cleaned.contains("POUND")) return "GBP";
        String letters = cleaned.replaceAll("[^A-Z]", "");
        return letters.length() >= 3 ? letters.substring(0, 3) : cleaned;
    }

    private static final String[] CANCELLED_TERMS = {
        "cancel", "cancelled", "canceled", "cancellation", "cancelation",
        "refund", "refunded", "chargeback", "reversed", "reversal",
        "failed", "declined", "disputed", "void", "voided"
    };

    /**
     * Statuses that explicitly mean "not money yet". This list is checked
     * before the positive terms so "Unpaid" cannot match "paid", "Incomplete"
     * cannot match "complete", and "Not delivered" cannot match "delivered".
     */
    private static final String[] NOT_COMPLETED_TERMS = {
        "unpaid", "not paid", "partially paid", "partly paid", "partial",
        "incomplete", "not complete", "not completed", "not yet", "not delivered",
        "undelivered", "not cleared", "pending", "clearance", "processing",
        "in progress", "in-progress", "on hold", "awaiting", "overdue",
        "expired", "void", "voided", "draft", "unavailable", "not available",
        "not received", "not started"
    };

    private static final String[] COMPLETED_TERMS = {
        "completed", "complete", "cleared", "paid", "delivered", "available",
        "released", "settled", "success", "successful", "approved", "received",
        "done", "finished"
    };

    /** Statuses/text that make a row non-income even if the type looks like a sale. */
    static boolean looksCancelled(String value) {
        String cleaned = clean(value);
        if (cleaned.isEmpty()) return false;
        return containsAnyPhrase(cleaned, CANCELLED_TERMS);
    }

    /**
     * Only a completed/cleared status is safe to count. A blank status is
     * allowed because several exports do not include a status column at all.
     */
    static boolean looksCompleted(String status) {
        String cleaned = clean(status);
        if (cleaned.isEmpty()) return true;
        if (looksCancelled(cleaned) || looksNotCompleted(cleaned)) return false;
        return containsAnyPhrase(cleaned, COMPLETED_TERMS);
    }

    private static boolean looksNotCompleted(String status) {
        String cleaned = clean(status);
        if (cleaned.isEmpty()) return false;
        return containsAnyPhrase(cleaned, NOT_COMPLETED_TERMS);
    }

    static String externalId(Platform platform, String suppliedId, LocalDate date, String description,
                             String client, double net, String currency) {
        String id = clean(suppliedId);
        if (!id.isEmpty()) return id;

        String fingerprint = String.join("|",
            platform.name(),
            date == null ? "" : date.toString(),
            clean(description),
            clean(client),
            String.format(Locale.US, "%.2f", net),
            currency);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(fingerprint.getBytes(StandardCharsets.UTF_8));
            return "hash:" + HexFormat.of().formatHex(digest, 0, 20);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", e);
        }
    }

    static String rawRow(List<String> row) {
        String raw = String.join(" | ", row);
        return raw.length() > 4000 ? raw.substring(0, 4000) : raw;
    }

    static boolean containsAny(String haystack, String... needles) {
        if (haystack == null) return false;
        String lower = haystack.toLowerCase(Locale.ROOT);
        for (String needle : needles) {
            if (lower.contains(needle)) return true;
        }
        return false;
    }

    /**
     * Word-aware "contains" used for status vocabulary. The match must start
     * at a word boundary, so {@code paid} does not match {@code unpaid},
     * {@code complete} does not match {@code incomplete}, and {@code delivered}
     * does not match {@code undelivered}. The end is deliberately open so a
     * stem also covers inflections ({@code cancel} matches {@code cancelled}).
     */
    static boolean containsAnyPhrase(String haystack, String... phrases) {
        if (haystack == null) return false;
        String lower = haystack.toLowerCase(Locale.ROOT);
        for (String phrase : phrases) {
            int from = 0;
            while (true) {
                int index = lower.indexOf(phrase, from);
                if (index < 0) break;
                boolean startsAtBoundary = index == 0
                    || !Character.isLetterOrDigit(lower.charAt(index - 1));
                if (startsAtBoundary) return true;
                from = index + 1;
            }
        }
        return false;
    }

    static boolean looksPending(String status, String description) {
        return containsAny(status, "pending", "clearance", "not cleared", "processing")
            || containsAny(description, "pending", "not cleared");
    }

    static List<String> warnings(List<String> existing, String warning) {
        if (warning == null || warning.isBlank()) return existing;
        List<String> combined = new ArrayList<>(existing);
        combined.add(warning);
        return combined;
    }
}
