package com.said.freelance.service;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentReceiptParserTest {

    @Test
    void ignoresAProcessingFeeBeforeTheNetPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-001",
            "Processing fee: $12.50\nAmount paid: $550.00");

        assertTrue(parsed.isPresent());
        assertEquals("INV-2026-001", parsed.get().invoiceNumber());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void aQuotedOlderTotalCannotOutrankTheNewPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received",
            "Paid: $220.00\n\n" +
                "On Mon, Jan 5, 2026, Billing <billing@example.com> wrote:\n" +
                "> Invoice #INV-2026-009\n" +
                "> Total: $900.00\n");

        assertTrue(parsed.isPresent());
        assertEquals("INV-2026-009", parsed.get().invoiceNumber());
        assertEquals(220.00, parsed.get().amount(), 0.001);
    }

    @Test
    void aFeeOnlyEmailIsNotTreatedAsAPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-001 processing fee",
            "Processing fee: $12.50");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void aNeutralTotalIsAcceptedWhenNoBetterLabelExists() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-001",
            "Total: $550.00");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void anAmountOnlyInTheQuotedReplyIsIgnored() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Re: Invoice INV-2026-001",
            "Thanks, I will pay this today.\n\n" +
                "-----Original Message-----\n" +
                "Invoice INV-2026-001\n" +
                "Amount paid: $550.00\n");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void aFeeAfterTheAmountDoesNotTurnThePaymentIntoAFee() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-002",
            "You received $550.00 after a $12.50 processing fee.");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void aFeeOnThePreviousLineDoesNotBecomeTheNextAmountsLabel() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-004",
            "$12.50 fee\n$550.00");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void aFeeOnTheNextLineDoesNotOverrideTheTotalOnItsOwnLine() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-003",
            "Total: $550.00\nProcessing fee: $12.50");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void anInvoiceWithoutAnyAmountIsNotAPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-001",
            "This is a reminder that the invoice is still open.");

        assertTrue(parsed.isEmpty());
    }
}
