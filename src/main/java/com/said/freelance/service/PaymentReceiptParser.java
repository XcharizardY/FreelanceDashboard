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
    // as a looser "Invoice #<token>" / "invoice: <token>" phrasing so manually
    // typed invoice numbers in a receipt still match.
    private static final Pattern INVOICE_NUMBER = Pattern.compile(
        "\\b(INV-\\d{4}-\\d{3,})\\b|(?:invoice|inv)\\s*[#:]?\\s*([A-Za-z0-9-]{4,})",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern AMOUNT = Pattern.compile(
        "\\$\\s?([0-9]{1,3}(?:,[0-9]{3})*(?:\\.[0-9]{2})?)"
    );

    public record ParsedPayment(String invoiceNumber, double amount) {}

    public static Optional<ParsedPayment> parse(String subject, String body) {
        String haystack = (subject == null ? "" : subject) + "\n" + (body == null ? "" : body);

        Matcher invoiceMatcher = INVOICE_NUMBER.matcher(haystack);
        if (!invoiceMatcher.find()) {
            return Optional.empty();
        }
        String invoiceNumber = invoiceMatcher.group(1) != null ? invoiceMatcher.group(1) : invoiceMatcher.group(2);

        Matcher amountMatcher = AMOUNT.matcher(haystack);
        if (!amountMatcher.find()) {
            return Optional.empty();
        }
        double amount;
        try {
            amount = Double.parseDouble(amountMatcher.group(1).replace(",", ""));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }

        return Optional.of(new ParsedPayment(invoiceNumber, amount));
    }
}
