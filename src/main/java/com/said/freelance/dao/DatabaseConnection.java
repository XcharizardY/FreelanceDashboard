package com.said.freelance.dao;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DatabaseConnection {
    /** Optional override used by tests/QA runs; defaults to the per-user data file. */
    private static final String DB_PATH_PROPERTY = "freelance.db.path";
    /**
     * Pre-per-user-location path. It is relative to the launch directory,
     * which is why the default moved: launching from another folder used to
     * silently create a second empty database, and OneDrive could sync the
     * financial file.
     */
    private static final String LEGACY_DB_PATH = "data/freelance.db";
    /**
     * Sample financial data is opt-in. A fake Paid invoice must never appear
     * in a real install's revenue.
     */
    private static final String SEED_PROPERTY = "freelance.db.seedSampleData";
    /**
     * The JavaFX Maven plugin forks the app JVM, so a plain
     * `mvn javafx:run -Dfreelance.db.seedSampleData=true` never reaches it.
     * The environment variable is inherited by the forked process and makes
     * the documented opt-in usable from the normal run command.
     */
    private static final String SEED_ENV = "FREELANCE_DB_SEED_SAMPLE_DATA";
    private static final String SAMPLE_SEEDED_KEY = "sample_data_seeded";
    private static final Pattern INVOICE_NUMBER_PATTERN = Pattern.compile("^INV-(\\d{4})-(\\d+)$");

    private static volatile boolean initialized = false;

    public static synchronized void initialize() {
        if (initialized) return;

        Path databaseFile = resolveDatabaseFile();
        Path dataDir = databaseFile.getParent();
        try {
            if (dataDir != null) {
                Files.createDirectories(dataDir);
            }
        } catch (IOException e) {
            throw new RuntimeException("Could not create the database directory: " + dataDir, e);
        }

        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement stmt = conn.createStatement()) {

            stmt.execute("PRAGMA foreign_keys = ON");
            // The optional Python Time Inbox writer shares this local file.
            // Wait briefly for a concurrent write instead of failing a review
            // or tracker insert immediately with "database is locked".
            stmt.execute("PRAGMA busy_timeout = 5000");

            try (InputStream is = DatabaseConnection.class.getResourceAsStream("/schema.sql")) {
                if (is == null) {
                    throw new IOException("schema.sql not found on classpath");
                }
                String sql = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                for (String statement : sql.split(";")) {
                    String trimmed = statement.trim();
                    if (!trimmed.isEmpty()) {
                        try (Statement schemaStatement = conn.createStatement()) {
                            schemaStatement.execute(trimmed);
                        }
                    }
                }
            }

            // Migration: databases created before the invoice_id column existed
            // won't have it, since CREATE TABLE IF NOT EXISTS is a no-op on an
            // existing table. Add it defensively; SQLite has no
            // "ADD COLUMN IF NOT EXISTS", so on every subsequent launch this
            // will throw "duplicate column name" - which we deliberately ignore.
            addColumnIfMissing(conn,
                "ALTER TABLE time_entries ADD COLUMN invoice_id INTEGER DEFAULT NULL REFERENCES invoices(id) ON DELETE SET NULL");

            // Same pattern for estimated_hours on projects.
            addColumnIfMissing(conn, "ALTER TABLE projects ADD COLUMN estimated_hours REAL DEFAULT NULL");

            // Set when an entry is attached to an invoice and deliberately
            // kept if that invoice is later deleted, so hours are never
            // silently re-billed.
            addColumnIfMissing(conn, "ALTER TABLE time_entries ADD COLUMN billed_at DATETIME DEFAULT NULL");

            // Snapshot column for payment reconciliation. Older databases only
            // stored the invoice number on payment_events.
            addColumnIfMissing(conn, "ALTER TABLE payment_events ADD COLUMN invoice_id INTEGER DEFAULT NULL");

            // Parser guidance (pending clearance, non-USD, fee, ...) is stored
            // with the staged row so the review screen can reproduce the
            // parser's default-selection decision after a restart.
            addColumnIfMissing(conn, "ALTER TABLE platform_income ADD COLUMN review_note TEXT");
            addColumnIfMissing(conn, "ALTER TABLE payment_events ADD COLUMN currency TEXT NOT NULL DEFAULT 'USD'");

            // These indexes depend on migrated columns, so they cannot live in
            // schema.sql (which runs before the ALTER TABLE statements above).
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_time_entries_invoice ON time_entries(invoice_id)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_time_entries_unbilled " +
                "ON time_entries(project_id) WHERE invoice_id IS NULL AND billed_at IS NULL");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_payment_events_invoice_id ON payment_events(invoice_id)");
            // Invoice numbers are compared case-insensitively during payment
            // reconciliation, so two numbers that differ only by case must not
            // coexist. Old databases with such a pair keep working; the index
            // is skipped and the app logs why.
            try {
                stmt.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_invoices_number_nocase " +
                    "ON invoices(invoice_number COLLATE NOCASE)");
            } catch (SQLException e) {
                System.err.println("Warning: duplicate invoice numbers prevent the case-insensitive " +
                    "unique index - " + e.getMessage());
            }

            backfillBilledAt(conn);
            backfillPaymentEventInvoiceIds(conn);
            backfillPaidInvoicePayments(conn);
            syncInvoiceSequences(conn);

            if (seedSampleDataRequested()) {
                seedSampleDataIfEmpty(conn);
            }

            initialized = true;
        } catch (SQLException | IOException e) {
            throw new RuntimeException("Failed to initialize database at " + databaseFile, e);
        }
    }

    /** Sample rows are loaded only when explicitly requested, never by default. */
    static boolean seedSampleDataRequested() {
        return "true".equalsIgnoreCase(System.getProperty(SEED_PROPERTY))
            || "true".equalsIgnoreCase(System.getenv(SEED_ENV));
    }

    /**
     * Database location: an explicit {@code -Dfreelance.db.path} wins (used
     * by tests and portable installs). Otherwise the file lives in a fixed
     * per-user folder, not in the launch directory, so changing folders or
     * syncing the project folder cannot silently move financial data.
     */
    static Path resolveDatabaseFile() {
        String override = System.getProperty(DB_PATH_PROPERTY);
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath();
        }

        Path target = defaultDatabaseFile();
        Path legacy = Path.of(LEGACY_DB_PATH).toAbsolutePath();
        migrateLegacyIfNeeded(target, legacy);
        return target;
    }

    /**
     * Moves the old launch-directory database only when the new per-user
     * database does not exist yet. If both exist, the new one wins; the old
     * file is left untouched and a warning explains how to recover it. It is
     * never silently deleted or merged, because merging two financial
     * databases automatically would be unsafe.
     */
    static void migrateLegacyIfNeeded(Path target, Path legacy) {
        if (!Files.exists(legacy)) {
            return;
        }
        if (Files.exists(target)) {
            warnLegacyDatabaseIgnored(legacy, target);
            return;
        }
        try {
            migrateLegacyDatabase(legacy, target);
        } catch (IOException e) {
            throw new RuntimeException(
                "Found an existing database at " + legacy + " but could not move it to " +
                    target + ". Move the file manually (or pass -D" + DB_PATH_PROPERTY +
                    "=...) before starting the app again.", e);
        }
    }

    private static volatile boolean legacyShadowedWarningPrinted = false;
    /**
     * Startup warnings are queued so a double-click launch can show them in a
     * dialog; stderr alone is invisible outside a console.
     */
    private static final List<String> startupWarnings = new CopyOnWriteArrayList<>();

    /** Returns the queued startup warnings and clears them. */
    public static List<String> consumeStartupWarnings() {
        List<String> warnings = new ArrayList<>(startupWarnings);
        startupWarnings.clear();
        return warnings;
    }

    private static void warnLegacyDatabaseIgnored(Path legacy, Path target) {
        if (legacyShadowedWarningPrinted) return;
        legacyShadowedWarningPrinted = true;
        String warning = "Both " + target + " and the legacy database " + legacy +
            " exist. Using " + target + " and leaving " + legacy + " untouched. " +
            "Move or delete the legacy file manually if it contains data you need.";
        startupWarnings.add(warning);
        System.err.println("Warning: " + warning);
    }

    static Path defaultDatabaseFile() {
        return defaultDatabaseFile(System.getenv("LOCALAPPDATA"),
            System.getProperty("user.home"));
    }

    static Path defaultDatabaseFile(String localAppData, String userHome) {
        if (localAppData != null && !localAppData.isBlank()) {
            return Path.of(localAppData, "FreelanceDashboard", "freelance.db").toAbsolutePath();
        }
        return Path.of(userHome, ".freelance-dashboard", "freelance.db").toAbsolutePath();
    }

    /**
     * Copies the database and any WAL sidecars to the new location before
     * deleting the originals. Copying first means a failure never leaves the
     * only usable database half-moved. The legacy files are only deleted
     * after every copy succeeds.
     */
    static void migrateLegacyDatabase(Path legacy, Path target) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        List<Path> sources = new ArrayList<>();
        sources.add(legacy);
        for (String suffix : List.of("-wal", "-shm")) {
            Path sidecar = Path.of(legacy + suffix);
            if (Files.exists(sidecar)) sources.add(sidecar);
        }

        List<Path> copied = new ArrayList<>();
        try {
            for (Path source : sources) {
                String suffix = source.getFileName().toString()
                    .substring(legacy.getFileName().toString().length());
                Path destination = Path.of(target + suffix);
                Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
                copied.add(destination);
            }
        } catch (IOException e) {
            for (Path destination : copied) {
                try {
                    Files.deleteIfExists(destination);
                } catch (IOException ignored) {
                    // Best-effort cleanup; the original files are untouched.
                }
            }
            throw e;
        }

        for (Path source : sources) {
            try {
                Files.deleteIfExists(source);
            } catch (IOException e) {
                // The copy is complete and will be used on the next launch.
                // Leaving a stale legacy file is safer than failing startup.
                System.err.println("Warning: copied the database but could not remove " +
                    source + " - " + e.getMessage());
            }
        }
    }

    private static void addColumnIfMissing(Connection conn, String sql) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        } catch (SQLException e) {
            String message = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
            if (!message.contains("duplicate column")) {
                throw e;
            }
        }
    }

    /** Marks existing billed entries so deleting an invoice cannot re-bill them. */
    private static void backfillBilledAt(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                "UPDATE time_entries SET billed_at = COALESCE(created_at, CURRENT_TIMESTAMP) " +
                "WHERE invoice_id IS NOT NULL AND billed_at IS NULL");
        }
    }

    /**
     * Older payment_events rows only have invoice_number. Link them to an
     * invoice only when exactly one invoice matches and the event is not
     * older than that invoice; this keeps a payment from a deleted invoice
     * from silently attaching to a later invoice that reused its number.
     */
    private static void backfillPaymentEventInvoiceIds(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                "UPDATE payment_events SET invoice_id = (" +
                "  SELECT i.id FROM invoices i " +
                "  WHERE i.invoice_number = payment_events.invoice_number COLLATE NOCASE " +
                "  AND date(payment_events.processed_at) >= i.issue_date" +
                ") WHERE invoice_id IS NULL AND (" +
                "  SELECT COUNT(*) FROM invoices i " +
                "  WHERE i.invoice_number = payment_events.invoice_number COLLATE NOCASE " +
                "  AND date(payment_events.processed_at) >= i.issue_date" +
                ") = 1");
        }
    }

    /**
     * Invoices marked Paid before the app recorded manual payments have no
     * ledger row. The dashboard now reports cash collected from
     * payment_events, so preserve those historical payments as MANUAL rows.
     * The NOT EXISTS guard makes this idempotent and leaves invoices that
     * already have live payment events untouched.
     */
    private static void backfillPaidInvoicePayments(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                "INSERT INTO payment_events " +
                "(invoice_number, amount, source, status, message_id, invoice_id, processed_at) " +
                "SELECT i.invoice_number, i.amount, 'MANUAL', 'MATCHED', " +
                "       'migration-paid:' || i.id, i.id, COALESCE(i.issue_date, date('now')) " +
                "FROM invoices i WHERE i.status = 'Paid' AND NOT EXISTS (" +
                "  SELECT 1 FROM payment_events pe WHERE pe.invoice_id = i.id OR " +
                "  (pe.invoice_id IS NULL AND pe.invoice_number = i.invoice_number COLLATE NOCASE))");
        }
    }

    /**
     * Initialises the persistent invoice counters from any invoices already in
     * the database. MAX() on conflict means a counter that is already ahead
     * (because invoices were deleted) is never lowered.
     */
    private static void syncInvoiceSequences(Connection conn) throws SQLException {
        Map<Integer, Integer> maxByYear = new HashMap<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT invoice_number FROM invoices")) {
            while (rs.next()) {
                String invoiceNumber = rs.getString(1);
                if (invoiceNumber == null) continue;
                Matcher matcher = INVOICE_NUMBER_PATTERN.matcher(invoiceNumber);
                if (!matcher.matches()) continue;
                int year = Integer.parseInt(matcher.group(1));
                int sequence = Integer.parseInt(matcher.group(2));
                maxByYear.merge(year, sequence, Math::max);
            }
        }
        if (maxByYear.isEmpty()) return;

        try (PreparedStatement stmt = conn.prepareStatement(
            "INSERT INTO invoice_sequences(year, last_seq) VALUES(?, ?) " +
            "ON CONFLICT(year) DO UPDATE SET last_seq = MAX(last_seq, excluded.last_seq)")) {
            for (Map.Entry<Integer, Integer> entry : maxByYear.entrySet()) {
                stmt.setInt(1, entry.getKey());
                stmt.setInt(2, entry.getValue());
                stmt.executeUpdate();
            }
        }
    }

    private static boolean isMetaSet(Connection conn, String key) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(
            "SELECT meta_value FROM app_meta WHERE meta_key = ?")) {
            stmt.setString(1, key);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void setMeta(Connection conn, String key, String value) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(
            "INSERT INTO app_meta(meta_key, meta_value) VALUES(?, ?) " +
            "ON CONFLICT(meta_key) DO UPDATE SET meta_value = excluded.meta_value")) {
            stmt.setString(1, key);
            stmt.setString(2, value);
            stmt.executeUpdate();
        }
    }

    /**
     * Seeds a small set of realistic sample records exactly once. The
     * app_meta flag matters: checking "are there any clients?" would re-seed
     * every time the user deliberately deleted all clients.
     */
    private static void seedSampleDataIfEmpty(Connection conn) {
        try {
            if (isMetaSet(conn, SAMPLE_SEEDED_KEY)) {
                return;
            }
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM clients")) {
                if (rs.next() && rs.getInt(1) > 0) {
                    // Existing real data: remember that seeding is done.
                    setMeta(conn, SAMPLE_SEEDED_KEY, "true");
                    return;
                }
            }
        } catch (SQLException e) {
            return;
        }

        try {
            conn.setAutoCommit(false);
            try {
                int avaId = insertAndReturnId(conn,
                    "INSERT INTO clients (name, email, company) VALUES (?, ?, ?)",
                    "Ava Thompson", "ava@brightloop.co", "Bright Loop Studio");
                int marcusId = insertAndReturnId(conn,
                    "INSERT INTO clients (name, email, company) VALUES (?, ?, ?)",
                    "Marcus Chen", "marcus@fernbridge.io", "Fernbridge Consulting");

                int brandProjectId = insertAndReturnId(conn,
                    "INSERT INTO projects (name, client_id, status, description, estimated_hours) " +
                    "VALUES (?, ?, ?, ?, ?)",
                    "Brand Website Redesign", avaId, "Active",
                    "Full redesign of the marketing site and blog.", 40.0);
                int dashboardProjectId = insertAndReturnId(conn,
                    "INSERT INTO projects (name, client_id, status, description, estimated_hours) " +
                    "VALUES (?, ?, ?, ?, ?)",
                    "Internal Dashboard MVP", marcusId, "Active",
                    "First version of the internal ops dashboard.", 60.0);

                insertTimeEntry(conn, brandProjectId, "Homepage wireframes", 3.5);
                insertTimeEntry(conn, brandProjectId, "Client feedback revisions", 2.0);
                insertTimeEntry(conn, dashboardProjectId, "Database schema planning", 4.25);

                int sampleInvoiceId = insertAndReturnId(conn,
                    "INSERT INTO invoices (invoice_number, client_id, amount, issue_date, status) " +
                    "VALUES (?, ?, ?, date('now', '-10 days'), 'Paid')",
                    "INV-SAMPLE-001", avaId, 550.00);

                // Keep the sample invoice and its ledger entry consistent: the
                // dashboard reports cash collected from payment_events, not
                // from invoice issue dates.
                try (PreparedStatement payment = conn.prepareStatement(
                    "INSERT INTO payment_events " +
                    "(invoice_number, amount, source, status, message_id, invoice_id, processed_at) " +
                    "VALUES ('INV-SAMPLE-001', 550.00, 'MANUAL', 'MATCHED', " +
                    "'sample-payment-001', ?, datetime('now', '-10 days'))")) {
                    payment.setInt(1, sampleInvoiceId);
                    payment.executeUpdate();
                }

                // Commit the flag atomically with the sample rows so a failed
                // seed is retried later and a successful one never repeats.
                setMeta(conn, SAMPLE_SEEDED_KEY, "true");
                conn.commit();
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                // Non-fatal: a failed seed just means an emptier app on first run, not a broken one.
                System.err.println("Warning: could not seed sample data - " + e.getMessage());
            } finally {
                try {
                    conn.setAutoCommit(true);
                } catch (SQLException ignored) {
                    // The connection is about to be closed; nothing useful to do here.
                }
            }
        } catch (SQLException e) {
            // setAutoCommit(false) itself failed; nothing to roll back.
            System.err.println("Warning: could not start sample-data seed - " + e.getMessage());
        }
    }

    private static int insertAndReturnId(Connection conn, String sql, Object... values) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            for (int i = 0; i < values.length; i++) {
                stmt.setObject(i + 1, values[i]);
            }
            stmt.executeUpdate();
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
        }
        throw new SQLException("No generated key returned for: " + sql);
    }

    private static void insertTimeEntry(Connection conn, int projectId, String description, double hours)
            throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(
            "INSERT INTO time_entries (project_id, task_description, duration_hours) VALUES (?, ?, ?)")) {
            stmt.setInt(1, projectId);
            stmt.setString(2, description);
            stmt.setDouble(3, hours);
            stmt.executeUpdate();
        }
    }

    /** Test-only: forget initialization so the next call can open a different database. */
    static synchronized void resetForTests() {
        initialized = false;
        legacyShadowedWarningPrinted = false;
        startupWarnings.clear();
    }

    public static Connection getConnection() throws SQLException {
        if (!initialized) {
            initialize();
        }
        Path databaseFile = resolveDatabaseFile();
        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON");
            stmt.execute("PRAGMA busy_timeout = 5000");
        }
        return conn;
    }
}
