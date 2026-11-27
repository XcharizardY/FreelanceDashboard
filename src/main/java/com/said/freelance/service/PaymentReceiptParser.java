package com.said.freelance.service;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Best-effort extraction of "which invoice, how much" out of a plaintext
 * payment receipt email body. This is intentionally simple regex matching,
 * not a real parser for Stripe/PayPal's actual template markup - receipt
 * wording varies by gateway and changes over time, so treat a parse miss
 * as expected/normal (it just means that email is skipped, not a crash),
 * and revisit the patterns if your gateway's real wording doesn't match.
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

    public record ParsedPayment(String invoiceNumber, double amount) {}

    public static Optional<ParsedPayment> parse(String subject, String body) {
        String haystack = (subject == null ? "" : subject) + "\n" + (body == null ? "" : body);

        Matcher invoiceMatcher = INVOICE_NUMBER.matcher(haystack);
        if (!invoiceMatcher.find()) {
            return Optional.empty();
        }
        String invoiceNumber = invoiceMatcher.group(1);
        if (invoiceNumber == null) invoiceNumber = invoiceMatcher.group(2);
        if (invoiceNumber == null) invoiceNumber = invoiceMatcher.group(3);

        Matcher amountMatcher = AMOUNT.matcher(haystack);
        if (!amountMatcher.find()) {
            return Optional.empty();
        }
        String rawAmount = amountMatcher.group(1) != null ? amountMatcher.group(1) : amountMatcher.group(2);
        double amount;
        try {
            amount = Double.parseDouble(rawAmount.replace(",", ""));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }

        return Optional.of(new ParsedPayment(invoiceNumber, amount));
    }
}
