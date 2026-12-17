package com.said.freelance.dao;

import com.said.freelance.model.TimeEntry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvoiceDaoTest {

    @TempDir
    Path tempDir;

    private final InvoiceDao invoiceDao = new InvoiceDao();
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
    void numberingAdvancesEvenAfterTheLatestInvoiceIsDeleted() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");

        InvoiceDao.CreatedInvoice first = invoiceDao.createInvoice(
            clientId, 100, "2026-01-01", "Draft", List.of());
        invoiceDao.deleteInvoice(first.id());

        InvoiceDao.CreatedInvoice second = invoiceDao.createInvoice(
            clientId, 100, "2026-01-02", "Draft", List.of());

        assertNotEquals(first.invoiceNumber(), second.invoiceNumber());
        assertTrue(sequence(second.invoiceNumber()) > sequence(first.invoiceNumber()));
    }

    @Test
    void onlyTheSelectedEntriesAreAttachedToTheInvoice() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        int included = TestDatabase.insertTimeEntry(projectId, "Design", 2.5);
        int excluded = TestDatabase.insertTimeEntry(projectId, "Build", 4.0);

        InvoiceDao.CreatedInvoice invoice = invoiceDao.createInvoice(
            clientId, 500, "2026-01-03", "Draft", List.of(included));

        assertEquals(invoice.id(),
            TestDatabase.queryInt("SELECT invoice_id FROM time_entries WHERE id = ?", included));
        assertNotNull(
            TestDatabase.queryString("SELECT billed_at FROM time_entries WHERE id = ?", included));
        assertNull(TestDatabase.queryString("SELECT invoice_id FROM time_entries WHERE id = ?", excluded));
        assertNull(TestDatabase.queryString("SELECT billed_at FROM time_entries WHERE id = ?", excluded));
    }

    @Test
    void creatingAnInvoiceWithoutSelectingHoursLeavesThemUnbilled() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        TestDatabase.insertTimeEntry(projectId, "Design", 2.5);

        invoiceDao.createInvoice(clientId, 500, "2026-01-03", "Draft", List.of());

        assertEquals(0, TestDatabase.queryInt(
            "SELECT COUNT(*) FROM time_entries WHERE invoice_id IS NOT NULL"));
        assertEquals(1, invoiceDao.getUnbilledEntries(clientId).size());
    }

    @Test
    void deletingADraftInvoiceReturnsItsHoursToTheUnbilledPool() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        int entryId = TestDatabase.insertTimeEntry(projectId, "Design", 2.5);

        InvoiceDao.CreatedInvoice invoice = invoiceDao.createInvoice(
            clientId, 500, "2026-01-03", "Draft", List.of(entryId));
        invoiceDao.deleteInvoice(invoice.id());

        assertNull(TestDatabase.queryString("SELECT invoice_id FROM time_entries WHERE id = ?", entryId));
        assertNull(TestDatabase.queryString("SELECT billed_at FROM time_entries WHERE id = ?", entryId));
        List<TimeEntry> unbilled = invoiceDao.getUnbilledEntries(clientId);
        assertEquals(1, unbilled.size());
        assertEquals(entryId, unbilled.get(0).getId());
    }

    @Test
    void deletingAPaidInvoiceDoesNotReleaseAlreadyPaidHours() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        int entryId = TestDatabase.insertTimeEntry(projectId, "Design", 2.5);

        InvoiceDao.CreatedInvoice invoice = invoiceDao.createInvoice(
            clientId, 500, "2026-01-03", "Sent", List.of(entryId));
        assertTrue(paymentEventDao.recordManualPayment(invoice.id()));

        assertThrows(SQLException.class, () -> invoiceDao.deleteInvoice(invoice.id()),
            "The DAO must refuse to delete an invoice with recorded payments");

        // Even if a paid invoice is removed by some other path (manual SQL,
        // future migration, bug), the billed_at marker deliberately survives
        // the FK's ON DELETE SET NULL and must still keep the hours out of the
        // unbilled pool.
        TestDatabase.execute("DELETE FROM invoices WHERE id = ?", invoice.id());

        assertNull(TestDatabase.queryString("SELECT invoice_id FROM time_entries WHERE id = ?", entryId));
        assertNotNull(TestDatabase.queryString("SELECT billed_at FROM time_entries WHERE id = ?", entryId));
        assertTrue(invoiceDao.getUnbilledEntries(clientId).isEmpty());

        // A stale selection containing those already-billed hours must now
        // fail the whole create instead of silently saving an invoice whose
        // amount does not match the hours attached to it.
        assertThrows(SQLException.class, () -> invoiceDao.createInvoice(
            clientId, 500, "2026-01-04", "Draft", List.of(entryId)));
        assertNull(TestDatabase.queryString("SELECT invoice_id FROM time_entries WHERE id = ?", entryId));
        assertTrue(invoiceDao.getUnbilledEntries(clientId).isEmpty());
        assertEquals(0, TestDatabase.queryInt(
            "SELECT COUNT(*) FROM invoices WHERE issue_date = '2026-01-04'"));
    }

    @Test
    void anInvoiceWithARecordedPaymentCannotBeDeleted() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        int entryId = TestDatabase.insertTimeEntry(projectId, "Design", 2.5);

        InvoiceDao.CreatedInvoice invoice = invoiceDao.createInvoice(
            clientId, 500, "2026-01-03", "Sent", List.of(entryId));
        paymentEventDao.recordEvent(invoice.invoiceNumber(), 40, "USD", "QA_SANDBOX", "partial-delete", null);

        assertThrows(SQLException.class, () -> invoiceDao.deleteInvoice(invoice.id()));

        assertEquals(invoice.id(), TestDatabase.queryInt(
            "SELECT invoice_id FROM time_entries WHERE id = ?", entryId));
        assertEquals(1, TestDatabase.queryInt(
            "SELECT COUNT(*) FROM invoices WHERE id = ?", invoice.id()));
    }

    @Test
    void aStaleTimeEntrySelectionRollsBackTheWholeInvoice() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        int alreadyBilled = TestDatabase.insertTimeEntry(projectId, "Design", 2.5);
        int valid = TestDatabase.insertTimeEntry(projectId, "Build", 1.5);
        invoiceDao.createInvoice(clientId, 100, "2026-01-01", "Draft", List.of(alreadyBilled));

        int year = java.time.LocalDate.now().getYear();
        int sequenceBefore = TestDatabase.queryInt(
            "SELECT last_seq FROM invoice_sequences WHERE year = ?", year);
        int invoicesBefore = TestDatabase.queryInt("SELECT COUNT(*) FROM invoices");

        assertThrows(SQLException.class, () -> invoiceDao.createInvoice(
            clientId, 200, "2026-01-05", "Draft", List.of(alreadyBilled, valid)));

        assertEquals(invoicesBefore, TestDatabase.queryInt("SELECT COUNT(*) FROM invoices"),
            "No invoice row may survive a failed attachment");
        assertEquals(sequenceBefore, TestDatabase.queryInt(
            "SELECT last_seq FROM invoice_sequences WHERE year = ?", year),
            "A rolled-back invoice must not consume an invoice number");
        assertNull(TestDatabase.queryString(
            "SELECT invoice_id FROM time_entries WHERE id = ?", valid));
        assertNull(TestDatabase.queryString(
            "SELECT billed_at FROM time_entries WHERE id = ?", valid));
        assertEquals(1, invoiceDao.getUnbilledEntries(clientId).size());
    }

    @Test
    void anEntryFromAnotherClientRollsBackTheWholeInvoice() throws SQLException {
        int acmeId = TestDatabase.insertClient("Acme");
        int betaId = TestDatabase.insertClient("Beta");
        int acmeProject = TestDatabase.insertProject(acmeId, "Website");
        int betaProject = TestDatabase.insertProject(betaId, "App");
        int acmeEntry = TestDatabase.insertTimeEntry(acmeProject, "Design", 1.0);
        int betaEntry = TestDatabase.insertTimeEntry(betaProject, "Build", 2.0);

        assertThrows(SQLException.class, () -> invoiceDao.createInvoice(
            acmeId, 100, "2026-01-05", "Draft", List.of(acmeEntry, betaEntry)));

        assertEquals(0, TestDatabase.queryInt("SELECT COUNT(*) FROM invoices"));
        assertNull(TestDatabase.queryString(
            "SELECT invoice_id FROM time_entries WHERE id = ?", acmeEntry));
        assertEquals(1, invoiceDao.getUnbilledEntries(acmeId).size());
        assertEquals(1, invoiceDao.getUnbilledEntries(betaId).size());
    }

    @Test
    void duplicateSelectedIdsAreAttachedOnlyOnce() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        int entryId = TestDatabase.insertTimeEntry(projectId, "Design", 2.5);

        InvoiceDao.CreatedInvoice invoice = invoiceDao.createInvoice(
            clientId, 250, "2026-01-05", "Draft", List.of(entryId, entryId));

        assertEquals(invoice.id(), TestDatabase.queryInt(
            "SELECT invoice_id FROM time_entries WHERE id = ?", entryId));
        assertTrue(invoiceDao.getUnbilledEntries(clientId).isEmpty());
    }

    private int sequence(String invoiceNumber) {
        return Integer.parseInt(invoiceNumber.substring(invoiceNumber.lastIndexOf('-') + 1));
    }
}
