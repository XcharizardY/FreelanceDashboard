package com.said.freelance.dao;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentEventDaoTest {

    @TempDir
    Path tempDir;

    private final PaymentEventDao paymentEventDao = new PaymentEventDao();

    @BeforeEach
    void setUp() {
        TestDatabase.useFreshDatabase(tempDir);
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetForTests();
        System.clearProperty("freelance.db.path");
        System.clearProperty("freelance.db.seedSampleData");
    }

    @Test
    void manualPaymentMarksTheInvoicePaidOnlyOnce() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int invoiceId = TestDatabase.insertInvoice("INV-2099-001", clientId, 100, "Sent");

        assertTrue(paymentEventDao.recordManualPayment(invoiceId));
        assertFalse(paymentEventDao.recordManualPayment(invoiceId));

        assertEquals("Paid", TestDatabase.queryString("SELECT status FROM invoices WHERE id = ?", invoiceId));
        assertEquals(1, TestDatabase.queryInt("SELECT COUNT(*) FROM payment_events"));
        assertEquals(100.0,
            TestDatabase.queryDouble("SELECT amount FROM payment_events LIMIT 1"), 0.001);
    }

    @Test
    void partialPaymentsAccumulateUntilTheInvoiceIsPaid() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int invoiceId = TestDatabase.insertInvoice("INV-2099-002", clientId, 100, "Sent");

        var partial = paymentEventDao.recordEvent(
            "INV-2099-002", 40, "USD", "QA_SANDBOX", "msg-1", null);
        assertTrue(partial.inserted());
        assertEquals("PARTIAL", partial.event().getStatus());
        assertEquals("Sent", TestDatabase.queryString("SELECT status FROM invoices WHERE id = ?", invoiceId));

        var remainder = paymentEventDao.recordEvent(
            "INV-2099-002", 60, "USD", "QA_SANDBOX", "msg-2", null);
        assertTrue(remainder.inserted());
        assertEquals("MATCHED", remainder.event().getStatus());
        assertEquals("Paid", TestDatabase.queryString("SELECT status FROM invoices WHERE id = ?", invoiceId));
    }

    @Test
    void storedRawReceiptsAreCappedAtTheDaoBoundary() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        TestDatabase.insertInvoice("INV-2099-010", clientId, 100, "Sent");
        String oversized = "x".repeat(5000);

        paymentEventDao.recordEvent(
            "INV-2099-010", 100, "USD", "IMAP", "raw-cap", oversized);

        String stored = TestDatabase.queryString(
            "SELECT raw_receipt FROM payment_events WHERE message_id = 'raw-cap'");
        assertNotNull(stored);
        assertEquals(2_000, stored.indexOf("\n…[truncated]"));
        assertTrue(stored.length() < oversized.length());
    }

    @Test
    void aNonUsdPaymentCannotSettleAUsdInvoice() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int invoiceId = TestDatabase.insertInvoice("INV-2099-011", clientId, 100, "Sent");

        var result = paymentEventDao.recordEvent(
            "INV-2099-011", 100, "EUR", "IMAP", "euro-payment", null);

        assertTrue(result.inserted());
        assertEquals("UNMATCHED", result.event().getStatus());
        assertEquals("EUR", result.event().getCurrency());
        assertEquals("Sent", TestDatabase.queryString(
            "SELECT status FROM invoices WHERE id = ?", invoiceId));
        assertEquals("EUR", TestDatabase.queryString(
            "SELECT currency FROM payment_events WHERE message_id = 'euro-payment'"));
    }

    @Test
    void aUsdPaymentAfterANonUsdEventStillSettlesTheInvoice() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int invoiceId = TestDatabase.insertInvoice("INV-2099-012", clientId, 100, "Sent");

        paymentEventDao.recordEvent(
            "INV-2099-012", 100, "EUR", "IMAP", "euro-first", null);
        var usd = paymentEventDao.recordEvent(
            "INV-2099-012", 100, "USD", "IMAP", "usd-second", null);

        assertEquals("MATCHED", usd.event().getStatus());
        assertEquals("Paid", TestDatabase.queryString(
            "SELECT status FROM invoices WHERE id = ?", invoiceId));
    }

    @Test
    void duplicateMessageIdIsIgnored() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        TestDatabase.insertInvoice("INV-2099-003", clientId, 100, "Sent");

        var first = paymentEventDao.recordEvent(
            "INV-2099-003", 100, "USD", "IMAP", "same-message", null);
        var second = paymentEventDao.recordEvent(
            "INV-2099-003", 100, "USD", "IMAP", "same-message", null);

        assertTrue(first.inserted());
        assertFalse(second.inserted());
        assertEquals(1, TestDatabase.queryInt("SELECT COUNT(*) FROM payment_events"));
    }

    @Test
    void overpaymentIsRejectedInsteadOfMarkingTheInvoicePaid() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int invoiceId = TestDatabase.insertInvoice("INV-2099-004", clientId, 100, "Sent");

        var result = paymentEventDao.recordEvent(
            "INV-2099-004", 150, "USD", "QA_SANDBOX", "msg-over", null);

        assertEquals("REJECTED", result.event().getStatus());
        assertEquals("Sent", TestDatabase.queryString("SELECT status FROM invoices WHERE id = ?", invoiceId));
    }

    @Test
    void manualPaymentAfterAPartialRecordsOnlyTheRemainingBalance() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int invoiceId = TestDatabase.insertInvoice("INV-2099-006", clientId, 100, "Sent");

        var partial = paymentEventDao.recordEvent(
            "INV-2099-006", 40, "USD", "QA_SANDBOX", "partial-1", null);
        assertEquals("PARTIAL", partial.event().getStatus());

        assertTrue(paymentEventDao.recordManualPayment(invoiceId));

        assertEquals("Paid", TestDatabase.queryString("SELECT status FROM invoices WHERE id = ?", invoiceId));
        assertEquals(100.0,
            TestDatabase.queryDouble("SELECT SUM(amount) FROM payment_events"), 0.001);
    }

    @Test
    void aRecycledInvoiceNumberDoesNotInheritOldPayments() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int oldInvoiceId = TestDatabase.insertInvoice("INV-2099-005", clientId, 100, "Sent");

        var oldPayment = paymentEventDao.recordEvent(
            "INV-2099-005", 100, "USD", "QA_SANDBOX", "old-payment", null);
        assertEquals("MATCHED", oldPayment.event().getStatus());

        // Simulate the pre-fix state: the number is freed when the old invoice
        // is deleted, then a different invoice gets the same number.
        TestDatabase.insert("DELETE FROM invoices WHERE id = ?", oldInvoiceId);
        int newInvoiceId = TestDatabase.insertInvoice("INV-2099-005", clientId, 100, "Sent");

        var newPayment = paymentEventDao.recordEvent(
            "INV-2099-005", 100, "USD", "QA_SANDBOX", "new-payment", null);

        assertTrue(newPayment.inserted());
        assertEquals("MATCHED", newPayment.event().getStatus());
        assertEquals("Paid", TestDatabase.queryString("SELECT status FROM invoices WHERE id = ?", newInvoiceId));
        assertEquals(newInvoiceId, TestDatabase.queryInt(
            "SELECT invoice_id FROM payment_events WHERE message_id = 'new-payment'"));
        assertEquals(oldInvoiceId, TestDatabase.queryInt(
            "SELECT invoice_id FROM payment_events WHERE message_id = 'old-payment'"));
    }
}
