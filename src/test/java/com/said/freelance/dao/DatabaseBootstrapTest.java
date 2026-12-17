package com.said.freelance.dao;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseBootstrapTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetForTests();
        System.clearProperty("freelance.db.path");
        System.clearProperty("freelance.db.seedSampleData");
    }

    @Test
    void aFreshDatabaseHasNoSeededFinancialDataByDefault() throws SQLException {
        Path database = tempDir.resolve("fresh.db");
        System.setProperty("freelance.db.path", database.toString());
        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();

        assertEquals(0, TestDatabase.queryInt("SELECT COUNT(*) FROM clients"));
        assertEquals(0, TestDatabase.queryInt("SELECT COUNT(*) FROM invoices"));
        assertEquals(0, TestDatabase.queryInt("SELECT COUNT(*) FROM payment_events"));
    }

    @Test
    void theDefaultDatabaseLivesInAFixedPerUserFolder() {
        Path database = DatabaseConnection.defaultDatabaseFile();

        assertTrue(database.isAbsolute());
        assertTrue(database.endsWith(Path.of("FreelanceDashboard", "freelance.db"))
                || database.endsWith(Path.of(".freelance-dashboard", "freelance.db")),
            "Unexpected default database path: " + database);
    }

    @Test
    void localAppDataIsPreferredAndHomeIsTheFallback() {
        Path local = tempDir.resolve("local");
        Path home = tempDir.resolve("home");

        assertEquals(local.resolve("FreelanceDashboard").resolve("freelance.db").toAbsolutePath(),
            DatabaseConnection.defaultDatabaseFile(local.toString(), home.toString()));
        assertEquals(home.resolve(".freelance-dashboard").resolve("freelance.db").toAbsolutePath(),
            DatabaseConnection.defaultDatabaseFile(" ", home.toString()));
    }

    @Test
    void aLegacyDatabaseAndItsWalAreCopiedBeforeTheOriginalsAreRemoved() throws IOException {
        Path legacy = tempDir.resolve("data").resolve("freelance.db");
        Files.createDirectories(legacy.getParent());
        Files.writeString(legacy, "database-bytes", StandardCharsets.UTF_8);
        Path legacyWal = Path.of(legacy + "-wal");
        Files.writeString(legacyWal, "wal-bytes", StandardCharsets.UTF_8);
        Path target = tempDir.resolve("local").resolve("FreelanceDashboard").resolve("freelance.db");

        DatabaseConnection.migrateLegacyDatabase(legacy, target);

        assertEquals("database-bytes", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals("wal-bytes", Files.readString(Path.of(target + "-wal"), StandardCharsets.UTF_8));
        assertFalse(Files.exists(legacy));
        assertFalse(Files.exists(legacyWal));
    }

    @Test
    void anExistingNewDatabaseWinsOverALegacyFileAndSaysSo() throws IOException {
        DatabaseConnection.resetForTests();
        Path target = tempDir.resolve("new").resolve("freelance.db");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "new-bytes", StandardCharsets.UTF_8);
        Path legacy = tempDir.resolve("data").resolve("freelance.db");
        Files.createDirectories(legacy.getParent());
        Files.writeString(legacy, "old-bytes", StandardCharsets.UTF_8);

        PrintStream originalErr = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
            DatabaseConnection.migrateLegacyIfNeeded(target, legacy);
        } finally {
            System.setErr(originalErr);
        }

        assertEquals("new-bytes", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals("old-bytes", Files.readString(legacy, StandardCharsets.UTF_8),
            "The legacy database must not be deleted or changed when the new one exists");
        String warning = captured.toString(StandardCharsets.UTF_8);
        assertTrue(warning.contains("leaving " + legacy + " untouched"), warning);

        List<String> queued = DatabaseConnection.consumeStartupWarnings();
        assertEquals(1, queued.size(), queued.toString());
        assertTrue(queued.get(0).contains("leaving " + legacy + " untouched"), queued.get(0));
        assertTrue(DatabaseConnection.consumeStartupWarnings().isEmpty(),
            "Startup warnings should be shown once, not again on every call");
    }

    @Test
    void sampleDataIsSeededAtMostOnce() throws SQLException {
        Path database = tempDir.resolve("seed.db");
        System.setProperty("freelance.db.path", database.toString());
        System.setProperty("freelance.db.seedSampleData", "true");
        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();

        assertTrue(TestDatabase.queryInt("SELECT COUNT(*) FROM clients") > 0);

        // Simulate a user clearing the app: invoices first (client FK is
        // restrictive), then clients. The seed flag must survive this.
        TestDatabase.execute("DELETE FROM invoices");
        TestDatabase.execute("DELETE FROM clients");
        assertEquals(0, TestDatabase.queryInt("SELECT COUNT(*) FROM clients"));

        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();

        assertEquals(0, TestDatabase.queryInt("SELECT COUNT(*) FROM clients"),
            "Deleting every client must not re-run the sample seed on the next launch");
    }

    @Test
    void paidInvoicesFromBeforeTheLedgerGetOneBackfillPayment() throws SQLException {
        TestDatabase.useFreshDatabase(tempDir);
        int clientId = TestDatabase.insertClient("Acme");
        TestDatabase.insertInvoice("INV-2099-007", clientId, 250, "Paid");

        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();
        assertEquals(1, TestDatabase.queryInt("SELECT COUNT(*) FROM payment_events"));
        assertEquals(250.0,
            TestDatabase.queryDouble("SELECT SUM(amount) FROM payment_events"), 0.001);

        // Restarting must not insert a second copy of the same historical payment.
        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();
        assertEquals(1, TestDatabase.queryInt("SELECT COUNT(*) FROM payment_events"));
    }

    @Test
    void platformIncomeReviewNoteIsAddedToAnExistingTable() throws SQLException {
        TestDatabase.useFreshDatabase(tempDir);
        // Simulate a database created by an earlier build whose
        // platform_income table predates the review note.
        TestDatabase.execute("ALTER TABLE platform_income DROP COLUMN review_note");

        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();

        assertEquals(1, TestDatabase.queryInt(
            "SELECT COUNT(*) FROM pragma_table_info('platform_income') WHERE name = 'review_note'"));
    }

    @Test
    void paymentEventCurrencyIsAddedToAnExistingTable() throws SQLException {
        TestDatabase.useFreshDatabase(tempDir);
        // Simulate a database created before receipt currency was stored.
        TestDatabase.execute("ALTER TABLE payment_events DROP COLUMN currency");

        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();

        assertEquals(1, TestDatabase.queryInt(
            "SELECT COUNT(*) FROM pragma_table_info('payment_events') WHERE name = 'currency'"));

        TestDatabase.execute(
            "INSERT INTO payment_events (invoice_number, amount, source, status, message_id) " +
            "VALUES ('INV-2099-030', 10, 'IMAP', 'MATCHED', 'legacy-currency')");
        assertEquals("USD", TestDatabase.queryString(
            "SELECT currency FROM payment_events WHERE message_id = 'legacy-currency'"));
    }

    @Test
    void invoiceSequenceStartsAfterTheHighestExistingNumber() throws SQLException {
        TestDatabase.useFreshDatabase(tempDir);
        int clientId = TestDatabase.insertClient("Acme");
        int year = java.time.LocalDate.now().getYear();
        TestDatabase.insertInvoice("INV-" + year + "-005", clientId, 100, "Draft");

        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();

        InvoiceDao.CreatedInvoice created = new InvoiceDao().createInvoice(
            clientId, 100, "2026-12-01", "Draft", java.util.List.of());

        assertEquals("INV-" + year + "-006", created.invoiceNumber());
    }
}
