package com.said.freelance.service;

import com.said.freelance.util.Money;

import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Best-effort extraction of "which invoice, how much" out of a plaintext
 * payment receipt email body. This is intentionally simple label matching,
 * not a real parser for Stripe/PayPal's actual template markup - receipt
 * wording varies by gateway and changes over time, so treat a parse miss
 * as expected/normal (it just means that email is skipped, not a crash),
 * and revisit the patterns if your gateway's real wording doesn't match.
 *
 * <p>The parser deliberately does not take the first dollar amount in the
 * message. A receipt can mention a processing fee before the net payment,
 * and a reply can quote an older total above the amount actually paid. It
 * instead scores every amount by the label immediately before/after it
 * ({@code you received} beats {@code fee}), ignores quoted reply text when
 * looking for the new payment amount, and uses the invoice number from the
 * subject or the non-quoted body first.</p>
 */
public class PaymentReceiptParser {

    // Matches this app's own generated invoice numbers (INV-2026-001) as well
    // as explicit "Invoice #<token>" / "Invoice Number: <token>" phrasing.
    // The second alternative deliberately requires a '#' or ':' separator:
    // without one, ordinary prose like "Invoice total: $550.00" would treat
    // "total" as the invoice number.
    private static final Pattern INVOICE_NUMBER = Pattern.compile(
        "\\b(INV-\\d{4}-\\d{3,})\\b" +
        "|(?:invoice|inv)\\s*(?:#|:)\\s*([A-Za-z0-9][A-Za-z0-9-]{3,})" +
        "|(?:invoice|inv)\\s+(?:number|no\\.?)\\s*[:#]?\\s*([A-Za-z0-9][A-Za-z0-9-]{3,})",
        Pattern.CASE_INSENSITIVE
    );

    // Accepts "$1,234.56", "$1234.56", "USD 550.00" and "550.00 USD".
    // The two numeric alternatives are intentional: the comma-grouped branch
    // handles thousands separators, while the plain \d+ branch handles
    // unseparated values such as $1234.56 without truncating them to $123.
    private static final Pattern AMOUNT = Pattern.compile(
        "(?:\\$\\s*|\\bUSD\\s*)((?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d{1,2})?)" +
        "|\\b((?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d{1,2})?)\\s*USD\\b",
        Pattern.CASE_INSENSITIVE
    );

    /**
     * Lines that begin a quoted copy of an older message. Everything from
     * that marker onward is excluded from amount search so an old "total"
     * cannot outrank the new "paid" line.
     */
    private static final Pattern QUOTE_START = Pattern.compile(
        "(?i)^\\s*(?:on\\b.*\\bwrote\\s*:|[-_]{2,}\\s*original message\\s*[-_]{2,}|_{5,})\\s*$"
    );

    private static final String[] POSITIVE_LABELS = {
        "you will receive", "you'll receive", "payment received", "amount paid",
        "paid in full", "total paid", "net amount", "payment of", "received",
        "deposit", "paid", "net"
    };

    private static final String[] NEGATIVE_LABELS = {
        "balance due", "amount due", "payment due", "total due", "not paid", "unpaid",
        "processing fee", "service fee", "platform fee", "stripe fee", "subtotal",
        "chargeback", "refund", "discount", "fees", "fee", "taxes", "tax"
    };

    private static final String[] NEUTRAL_LABELS = {
        "invoice total", "total amount", "total", "amount", "charges", "charge"
    };

    public record ParsedPayment(String invoiceNumber, double amount) {}

    public static Optional<ParsedPayment> parse(String subject, String body) {
        String subjectText = subject == null ? "" : subject;
        String bodyText = body == null ? "" : body;
        String unquotedBody = stripQuotedText(bodyText);

        // Prefer the subject, then the current message. The whole body is a
        // last resort for the invoice number only: a reply may quote the
        // invoice it is paying without restating that number.
        Optional<String> invoiceNumber = findInvoiceNumber(subjectText)
            .or(() -> findInvoiceNumber(unquotedBody))
            .or(() -> findInvoiceNumber(bodyText));
        if (invoiceNumber.isEmpty()) {
            return Optional.empty();
        }

        // Amounts come only from the subject and the non-quoted body. A quote
        // is an old message; its totals must never be treated as new money.
        OptionalDouble amount = findAmount(subjectText + "\n" + unquotedBody);
        if (amount.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new ParsedPayment(invoiceNumber.get(), amount.getAsDouble()));
    }

    private static Optional<String> findInvoiceNumber(String text) {
        if (text == null || text.isBlank()) return Optional.empty();

        Matcher matcher = INVOICE_NUMBER.matcher(text);
        if (!matcher.find()) return Optional.empty();

        for (int group = 1; group <= 3; group++) {
            String value = matcher.group(group);
            if (value != null && !value.isBlank()) {
                return Optional.of(value.trim());
            }
        }
        return Optional.empty();
    }

    private static OptionalDouble findAmount(String text) {
        Candidate best = null;
        Matcher matcher = AMOUNT.matcher(text);

        while (matcher.find()) {
            String raw = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            OptionalDouble parsed = Money.parse(raw);
            if (parsed.isEmpty() || parsed.getAsDouble() <= 0) continue;

            int score = score(text, matcher.start(), matcher.end());
            if (score < 0) {
                // A fee-only email is not a payment. Better to skip it than
                // record the fee as if the client had paid that amount.
                continue;
            }

            if (best == null || score > best.score()
                    || (score == best.score() && matcher.start() > best.start())) {
                best = new Candidate(parsed.getAsDouble(), matcher.start(), score);
            }
        }

        return best == null ? OptionalDouble.empty() : OptionalDouble.of(best.amount());
    }

    private static int score(String text, int start, int end) {
        String before = text.substring(lineStart(text, start), start);
        if (before.isBlank()) {
            // A common receipt layout puts the label on its own line:
            // "Amount paid\n$550.00". Only borrow the previous line when it
            // contains no digits, so "$12.50 fee\n$550.00" cannot make the
            // second amount inherit the first amount's "fee" label.
            String previous = previousLine(text, start);
            if (previous != null && previous.chars().noneMatch(Character::isDigit)) {
                before = previous;
            }
        }
        if (before.length() > 80) before = before.substring(before.length() - 80);

        // Labels after the amount must be on the same line. Otherwise
        // "Total: $550.00\nProcessing fee: $12.50" would score the payment as
        // a fee just because the next line starts with "Processing".
        String after = text.substring(end, Math.min(text.length(), end + 24));
        int lineEnd = after.indexOf('\n');
        if (lineEnd >= 0) after = after.substring(0, lineEnd);

        if (endsWithLabel(before, NEGATIVE_LABELS)) return -100;
        if (endsWithLabel(before, POSITIVE_LABELS)) return 100;
        if (startsWithLabel(after, NEGATIVE_LABELS)) return -100;
        if (startsWithLabel(after, POSITIVE_LABELS)) return 100;
        if (endsWithLabel(before, NEUTRAL_LABELS)) return 10;
        return 0;
    }

    private static int lineStart(String text, int index) {
        int newline = text.lastIndexOf('\n', Math.max(0, index - 1));
        return newline + 1;
    }

    private static String previousLine(String text, int index) {
        int currentStart = lineStart(text, index);
        if (currentStart == 0) return null;
        int previousEnd = currentStart - 1;
        int previousStart = text.lastIndexOf('\n', previousEnd - 1) + 1;
        return text.substring(previousStart, previousEnd);
    }

    private static boolean endsWithLabel(String context, String[] labels) {
        String normalized = context.toLowerCase(Locale.ROOT)
            .replaceAll("[\\s:=–—-]+$", "");
        for (String label : labels) {
            if (normalized.endsWith(label)) {
                int index = normalized.length() - label.length();
                if (index == 0 || !Character.isLetterOrDigit(normalized.charAt(index - 1))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean startsWithLabel(String context, String[] labels) {
        String normalized = context.toLowerCase(Locale.ROOT)
            .replaceFirst("^[\\s:=–—-]+", "");
        for (String label : labels) {
            if (normalized.startsWith(label)) {
                int index = label.length();
                if (index == normalized.length()
                        || !Character.isLetterOrDigit(normalized.charAt(index))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String stripQuotedText(String text) {
        if (text == null || text.isBlank()) return "";

        StringBuilder kept = new StringBuilder(text.length());
        for (String line : text.split("\\R", -1)) {
            String trimmed = line.stripLeading();
            if (trimmed.startsWith(">")) continue;
            if (QUOTE_START.matcher(trimmed).matches()) break;
            kept.append(line).append('\n');
        }
        return kept.toString();
    }

    private record Candidate(double amount, int start, int score) {}
}
