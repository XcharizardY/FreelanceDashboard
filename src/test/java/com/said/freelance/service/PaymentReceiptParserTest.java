package com.said.freelance.service;

import org.junit.jupiter.api.Test;

import java.util.List;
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
    void aNeutralTotalAloneIsNotAPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-001",
            "Total: $550.00");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void aNeutralTotalIsAcceptedWhenTheMessageConfirmsPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-029",
            "Total: $550.00");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void anInvoiceSentEmailWithATotalIsNotAPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-030 sent",
            "Invoice total: $900.00\nDue date: February 1, 2026");

        assertTrue(parsed.isEmpty());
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
            "Payment received for invoice INV-2026-004",
            "$12.50 fee\n$550.00");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void aFeeOnTheNextLineDoesNotOverrideTheTotalOnItsOwnLine() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-003",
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

    @Test
    void failedDeclinedRefundedPendingAndScheduledMessagesAreNotPayments() {
        List<String[]> messages = List.of(
            new String[]{"Payment failed", "Invoice INV-2026-010\nAmount: $900.00"},
            new String[]{"Payment declined", "Invoice INV-2026-011\nAmount: $900.00"},
            new String[]{"Refund issued", "Refund of $450 issued for invoice INV-2026-012"},
            new String[]{"Dispute opened", "Dispute opened for $450 on invoice INV-2026-013"},
            new String[]{"Payment pending", "Invoice INV-2026-014\nAmount: $900.00"},
            new String[]{"Payment scheduled", "Invoice INV-2026-015\nAmount: $900.00"},
            new String[]{"Payment reminder", "Invoice INV-2026-016 is still open. Amount: $900.00"},
            new String[]{"Re: invoice INV-2026-017",
                "Your payment was declined.\nInvoice INV-2026-017\nAmount: $900.00"}
        );

        for (String[] message : messages) {
            Optional<PaymentReceiptParser.ParsedPayment> parsed =
                PaymentReceiptParser.parse(message[0], message[1]);
            assertTrue(parsed.isEmpty(),
                "Should not record: " + message[0] + " / " + message[1]);
        }
    }

    @Test
    void aRefundPolicyFooterDoesNotSkipARealPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-018",
            "Amount paid: $550.00\nRefund policy: https://example.com/refund-policy");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void aSubscriptionFooterDoesNotSkipARealPayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-026",
            "Amount paid: $550.00\nPaid with PayPal.\nCancel your subscription anytime.");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void anytimeInTheSameSentenceDoesNotHideAFailure() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment update",
            "Your payment failed. Try again anytime.\n" +
                "Invoice INV-2026-027\nAmount: $900.00");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void aStandaloneFailureLineIsEnoughToSkipTheEmail() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice update",
            "Failed.\nInvoice INV-2026-028\nAmount: $900.00");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void nonRefundableWordingDoesNotLookLikeARefund() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-025",
            "Amount paid: $550.00\nThis payment is non-refundable.");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void anEmailThatNamesTwoInvoicesIsSkipped() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received",
            "Invoice INV-2026-019\nAlso INV-2026-020\nAmount paid: $550.00");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void conflictingInvoiceNumbersInSubjectAndBodyAreSkipped() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-021",
            "Invoice INV-2026-022\nAmount paid: $550.00");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void theSameInvoiceInSubjectAndBodyIsNotAmbiguous() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-024",
            "Invoice INV-2026-024\nAmount paid: $550.00");

        assertTrue(parsed.isPresent());
        assertEquals("INV-2026-024", parsed.get().invoiceNumber());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void aPrefixedInvoiceNumberIsNotTreatedAsOurInvoice() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "PRE-INV-2026-023",
            "Amount paid: $550.00");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void failureWordingStillSkipsWhenTheSubjectLooksLikeAConfirmation() {
        List<String[]> messages = List.of(
            new String[]{"Payment received",
                "Payment of $900.00 did not go through. Invoice INV-2026-101"},
            new String[]{"Payment received",
                "Your payment bounced. Invoice INV-2026-102 Amount: $900.00"},
            new String[]{"Payment received",
                "The payment was returned. Invoice INV-2026-103 Amount: $900.00"},
            new String[]{"Payment received",
                "Payment failed: insufficient funds. Invoice INV-2026-104 Amount: $900.00"},
            new String[]{"Payment received",
                "Payment not completed. Invoice INV-2026-105 Amount: $900.00"},
            new String[]{"Payment received",
                "Payment on hold. Invoice INV-2026-106 Amount: $900.00"},
            new String[]{"Payment received",
                "Payment under review. Invoice INV-2026-107 Amount: $900.00"},
            new String[]{"Payment received",
                "Payment charged back. Invoice INV-2026-108 Amount: $900.00"},
            new String[]{"Payment received",
                "Payment not received. Invoice INV-2026-109 Amount: $900.00"},
            new String[]{"Payment received",
                "We are expecting your payment. Invoice INV-2026-110 Amount: $900.00"},
            new String[]{"Payment received",
                "Will be processed. Invoice INV-2026-111 Amount: $900.00"},
            new String[]{"Payment received",
                "Payment processing. Invoice INV-2026-112 Amount: $900.00"},
            new String[]{"Payment received",
                "Action required: confirm payment. Invoice INV-2026-113 Amount: $900.00"}
        );

        for (String[] message : messages) {
            Optional<PaymentReceiptParser.ParsedPayment> parsed =
                PaymentReceiptParser.parse(message[0], message[1]);
            assertTrue(parsed.isEmpty(),
                "Should not record: " + message[1]);
        }
    }

    @Test
    void aProcessingFeeLineDoesNotTripTheProcessingTerm() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-114",
            "Amount paid: $550.00\nProcessing fee: $12.50");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
    }

    @Test
    void footerTextAboutReceivingAnEmailIsNotPaymentConfirmation() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Invoice INV-2026-115",
            "Invoice total: $900.00\n" +
                "You received this email because you are a client of Example Studio.");

        assertTrue(parsed.isEmpty());
    }

    @Test
    void aEuroAmountWithCommaDecimalsIsParsedAsEur() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-116",
            "Amount paid: 550,00 €");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
        assertEquals("EUR", parsed.get().currency());
    }

    @Test
    void aEuroPrefixWithEuropeanGroupingIsParsed() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-117",
            "Amount paid: €1.234,56");

        assertTrue(parsed.isPresent());
        assertEquals(1234.56, parsed.get().amount(), 0.001);
        assertEquals("EUR", parsed.get().currency());
    }

    @Test
    void poundsAndOtherCurrencyCodesAreRecognized() {
        Optional<PaymentReceiptParser.ParsedPayment> pounds = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-118",
            "You received £99.50");
        assertTrue(pounds.isPresent());
        assertEquals(99.50, pounds.get().amount(), 0.001);
        assertEquals("GBP", pounds.get().currency());

        Optional<PaymentReceiptParser.ParsedPayment> canadian = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-119",
            "Amount paid: CA$1,200.00");
        assertTrue(canadian.isPresent());
        assertEquals(1200.00, canadian.get().amount(), 0.001);
        assertEquals("CAD", canadian.get().currency());

        Optional<PaymentReceiptParser.ParsedPayment> australian = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-120",
            "Amount paid: 300.00 AUD");
        assertTrue(australian.isPresent());
        assertEquals(300.00, australian.get().amount(), 0.001);
        assertEquals("AUD", australian.get().currency());
    }

    @Test
    void aFeeInAnotherCurrencyCannotRelabelThePayment() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-121",
            "Processing fee: €5.00\nAmount paid: $550.00");

        assertTrue(parsed.isPresent());
        assertEquals(550.00, parsed.get().amount(), 0.001);
        assertEquals("USD", parsed.get().currency());
    }

    @Test
    void aBareNumberWithoutACurrencyMarkerIsNotMoney() {
        Optional<PaymentReceiptParser.ParsedPayment> parsed = PaymentReceiptParser.parse(
            "Payment received for invoice INV-2026-122",
            "Amount paid: 550.00");

        assertTrue(parsed.isEmpty(),
            "Without a currency marker a year, count, or hours could be mistaken for money");
    }

    @Test
    void anInvoiceNumberBeforeTheAmountDoesNotStealTheCurrencySymbol() {
        for (String subject : List.of(
                "Payment received for INV-2026-001 $550.00",
                "Payment received INV-2026-001 $550.00")) {
            Optional<PaymentReceiptParser.ParsedPayment> parsed =
                PaymentReceiptParser.parse(subject, "");

            assertTrue(parsed.isPresent(), subject);
            assertEquals("INV-2026-001", parsed.get().invoiceNumber());
            assertEquals(550.00, parsed.get().amount(), 0.001);
            assertEquals("USD", parsed.get().currency());
        }
    }
}
