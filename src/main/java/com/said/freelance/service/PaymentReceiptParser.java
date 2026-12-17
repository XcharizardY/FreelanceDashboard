package com.said.freelance.service;

import com.said.freelance.util.Money;

import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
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
        "(?<![A-Za-z0-9-])(INV-\\d{4}-\\d{3,})(?![A-Za-z0-9-])" +
        "|(?:invoice|inv)\\s*(?:#|:)\\s*([A-Za-z0-9][A-Za-z0-9-]{3,})" +
        "|(?:invoice|inv)\\s+(?:number|no\\.?)\\s*[:#]?\\s*([A-Za-z0-9][A-Za-z0-9-]{3,})",
        Pattern.CASE_INSENSITIVE
    );

    // Accepts "$1,234.56", "$1234.56", "USD 550.00", "550.00 USD", "€550,00"
    // and "550,00 €". A currency marker (symbol or code) is required on at
    // least one side so invoice years and quantities are never mistaken for
    // money. The numeric part supports both decimal conventions; Money.parse
    // decides whether a comma is a decimal separator or a thousands separator.
    // A suffix must not be followed by another number: in
    // "INV-2026-001 $550.00" the '$' belongs to 550.00, not to 001.
    private static final Pattern AMOUNT = Pattern.compile(
        "(?:(?<prefix>US\\$|CA\\$|C\\$|A\\$|\\$|€|£|\\bUSD\\b|\\bEUR\\b|\\bGBP\\b|\\bCAD\\b|\\bAUD\\b)[\\s\\u00A0]*)?" +
        "(?<amount>(?:\\d{1,3}(?:[.,]\\d{3})+|\\d+)(?:[.,]\\d{1,2})?)" +
        "(?:[\\s\\u00A0]*(?<suffix>US\\$|CA\\$|C\\$|A\\$|USD\\b|EUR\\b|GBP\\b|CAD\\b|AUD\\b|€|£|\\$)(?![\\s\\u00A0]*\\d))?",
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
        "paid in full", "total paid", "net amount", "received",
        "deposit", "paid", "net"
    };

    /**
     * A message must explicitly confirm that money arrived. A bare total, an
     * invoice-sent notice, or a status update is not enough: those emails
     * routinely contain an invoice number and an amount without any payment.
     */
    private static final String[] CONFIRMATION_TERMS = {
        "amount paid", "payment received", "payment was received",
        "payment has been received", "received your payment", "you received",
        "you've received", "you will receive", "you'll receive", "paid in full",
        "total paid", "amount received", "funds received", "payment successful",
        "successful payment", "payment complete", "payment completed"
    };

    /**
     * Wording that is common in receipt footers and must not be mistaken for
     * a payment failure. It is removed before the negative scan so a line may
     * still carry a real failure next to harmless footer text.
     */
    private static final String[] SAFE_WORDING = {
        "processing fees", "processing fee",
        "no action required", "no action is required",
        "refund policy",
        "cancel anytime", "cancel subscription", "cancel your subscription",
        "cancel plan", "cancel your plan",
        "manage subscription", "manage your subscription", "subscription settings"
    };

    /**
     * Footer sentences that mention "email" must not count as confirmation.
     * Removed before looking for "you received"-style phrases.
     */
    private static final String[] EMAIL_BOILERPLATE = {
        "if you received this email in error",
        "you received this email", "you've received this email",
        "you have received this email", "you're receiving this email",
        "you are receiving this email", "you will receive a confirmation email",
        "you'll receive a confirmation email", "confirmation email",
        "email notification", "received this email", "receiving this email"
    };

    private static final String[] NEGATIVE_LABELS = {
        "balance due", "amount due", "payment due", "total due", "not paid", "unpaid",
        "processing fee", "service fee", "platform fee", "stripe fee", "subtotal",
        "chargeback", "refund", "discount", "fees", "fee", "taxes", "tax"
    };

    private static final String[] NEUTRAL_LABELS = {
        "invoice total", "total amount", "total", "amount", "charges", "charge"
    };

    /**
     * Wording that means the message is not evidence of received money. A
     * failed, reversed, or merely scheduled payment must never mark an
     * invoice paid. Matching requires whole words so "non-refundable" does
     * not look like a refund.
     */
    private static final String[] NON_PAYMENT_TERMS = {
        "failed", "failure", "declined", "denied", "rejected", "refund", "refunded",
        "dispute", "disputed", "chargeback", "charged back", "reversed", "reversal",
        "pending", "scheduled", "reminder", "unpaid", "not paid", "past due",
        "overdue", "unsuccessful", "not successful", "cancel", "cancelled", "canceled",
        "cancellation", "cancelation", "void", "voided", "expired", "incomplete",
        "not processed", "unable to process", "could not process",
        "did not go through", "didn't go through", "bounced", "returned",
        "insufficient funds", "not completed", "on hold", "under review",
        "not received", "expecting", "will be processed", "processing",
        "action required"
    };



    public record ParsedPayment(String invoiceNumber, double amount, String currency) {}

    public static Optional<ParsedPayment> parse(String subject, String body) {
        String subjectText = subject == null ? "" : subject;
        String bodyText = body == null ? "" : body;
        String unquotedBody = stripQuotedText(bodyText);

        if (hasNonPaymentIntent(subjectText, unquotedBody)) {
            return Optional.empty();
        }
        if (!hasPaymentConfirmation(subjectText, unquotedBody)) {
            return Optional.empty();
        }

        // Prefer the subject, then the current message. The whole body is a
        // last resort for the invoice number only: a reply may quote the
        // invoice it is paying without restating that number. If the two
        // current sources disagree, or either one names more than one
        // invoice, skip the email instead of guessing which invoice was paid.
        Set<String> subjectInvoices = findInvoiceNumbers(subjectText);
        Set<String> bodyInvoices = findInvoiceNumbers(unquotedBody);
        if (subjectInvoices.size() > 1 || bodyInvoices.size() > 1) {
            return Optional.empty();
        }
        if (!subjectInvoices.isEmpty() && !bodyInvoices.isEmpty()
                && !subjectInvoices.equals(bodyInvoices)) {
            return Optional.empty();
        }

        Optional<String> invoiceNumber = subjectInvoices.stream().findFirst()
            .or(() -> bodyInvoices.stream().findFirst());
        if (invoiceNumber.isEmpty()) {
            Set<String> allInvoices = findInvoiceNumbers(bodyText);
            if (allInvoices.size() > 1) {
                return Optional.empty();
            }
            invoiceNumber = allInvoices.stream().findFirst();
        }
        if (invoiceNumber.isEmpty()) {
            return Optional.empty();
        }

        // Amounts come only from the subject and the non-quoted body. A quote
        // is an old message; its totals must never be treated as new money.
        Optional<Money.ParsedAmount> parsedAmount = findAmountWithCurrency(subjectText + "\n" + unquotedBody);
        if (parsedAmount.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new ParsedPayment(invoiceNumber.get(), parsedAmount.get().amount(), parsedAmount.get().currency()));
    }

    private static Set<String> findInvoiceNumbers(String text) {
        Set<String> found = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (text == null || text.isBlank()) return found;

        Matcher matcher = INVOICE_NUMBER.matcher(text);
        while (matcher.find()) {
            for (int group = 1; group <= 3; group++) {
                String value = matcher.group(group);
                if (value != null && !value.isBlank()) {
                    found.add(value.trim());
                    break;
                }
            }
        }
        return found;
    }

    private static Optional<Money.ParsedAmount> findAmountWithCurrency(String text) {
        Candidate best = null;
        Matcher matcher = AMOUNT.matcher(text);

        while (matcher.find()) {
            String currency = currencyOf(matcher);
            if (currency == null) {
                // A bare number (invoice year, quantity, date) is not money.
                continue;
            }

            String raw = matcher.group("amount");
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
                best = new Candidate(parsed.getAsDouble(), currency, matcher.start(), score);
            }
        }

        return best == null
            ? Optional.empty()
            : Optional.of(new Money.ParsedAmount(best.amount(), best.currency()));
    }

    /** Reads the currency marker adjacent to the matched amount, if any. */
    private static String currencyOf(Matcher matcher) {
        String marker = matcher.group("prefix");
        if (marker == null) marker = matcher.group("suffix");
        if (marker == null || marker.isBlank()) return null;

        return switch (marker.toUpperCase(Locale.ROOT)) {
            case "$", "US$", "USD" -> "USD";
            case "€", "EUR" -> "EUR";
            case "£", "GBP" -> "GBP";
            case "CA$", "C$", "CAD" -> "CAD";
            case "A$", "AUD" -> "AUD";
            default -> null;
        };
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

    /**
     * A failed/declined/refunded/pending message is not a payment even when
     * it contains an invoice number and an amount. The subject and every
     * non-footer line of the current message are checked, so a standalone
     * "Failed." line cannot be missed. Review asked for a positive
     * confirmation gate; this word list stays as the second layer for
     * messages that contain both "payment received" and a failure status.
     */
    private static boolean hasNonPaymentIntent(String subject, String body) {
        if (containsPhrase(stripSafeWording(subject), NON_PAYMENT_TERMS)) return true;

        for (String line : body.split("\\R", -1)) {
            if (isFooterOrLink(line)) continue;
            if (containsPhrase(stripSafeWording(line), NON_PAYMENT_TERMS)) return true;
        }
        return false;
    }

    /**
     * The primary gate: only an explicit confirmation that money arrived
     * makes a receipt payable. Footer text is removed first so
     * "you received this email because..." cannot stand in for
     * "you received $550".
     */
    private static boolean hasPaymentConfirmation(String subject, String body) {
        if (containsPhrase(stripSafeWording(subject), CONFIRMATION_TERMS)) return true;

        for (String line : body.split("\\R", -1)) {
            if (isFooterOrLink(line)) continue;
            String cleaned = stripEmailBoilerplate(stripSafeWording(line));
            if (containsPhrase(cleaned, CONFIRMATION_TERMS)) return true;
        }
        return false;
    }

    private static boolean isFooterOrLink(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        return lower.contains("http://") || lower.contains("https://")
            || lower.contains("unsubscribe")
            || lower.contains("privacy policy")
            || lower.contains("terms of service")
            || lower.contains("terms & conditions")
            || lower.contains("view in browser");
    }

    /** Removes links and footer wording that contain otherwise negative words. */
    private static String stripSafeWording(String text) {
        String result = normalizeApostrophes(text == null ? "" : text);
        result = result.replaceAll("(?i)https?://\\S+", " ");
        for (String phrase : SAFE_WORDING) {
            result = result.replaceAll("(?i)" + Pattern.quote(phrase), " ");
        }
        return result;
    }

    private static String stripEmailBoilerplate(String text) {
        String result = text;
        for (String phrase : EMAIL_BOILERPLATE) {
            result = result.replaceAll("(?i)" + Pattern.quote(phrase), " ");
        }
        return result;
    }

    private static String normalizeApostrophes(String text) {
        return text.replace('\u2019', '\'').replace('\u2018', '\'');
    }

    private static boolean containsPhrase(String text, String[] phrases) {
        if (text == null || text.isBlank()) return false;
        String lower = normalizeApostrophes(text).toLowerCase(Locale.ROOT);
        for (String phrase : phrases) {
            String normalizedPhrase = normalizeApostrophes(phrase);
            int from = 0;
            while (true) {
                int index = lower.indexOf(normalizedPhrase, from);
                if (index < 0) break;
                int end = index + normalizedPhrase.length();
                boolean startsAtBoundary = index == 0
                    || !Character.isLetterOrDigit(lower.charAt(index - 1));
                boolean endsAtBoundary = end == lower.length()
                    || !Character.isLetterOrDigit(lower.charAt(end));
                if (startsAtBoundary && endsAtBoundary) return true;
                from = index + 1;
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

    private record Candidate(double amount, String currency, int start, int score) {}
}
