package com.said.freelance.dao;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;

public class DatabaseConnection {
    /** Optional override used by tests/QA runs; defaults to the app's local data file. */
    private static final String DB_PATH_PROPERTY = "freelance.db.path";
    private static final String DEFAULT_DB_PATH = "data/freelance.db";

    private static volatile boolean initialized = false;

    public static synchronized void initialize() {
        if (initialized) return;

        Path databaseFile = Path.of(System.getProperty(DB_PATH_PROPERTY, DEFAULT_DB_PATH)).toAbsolutePath();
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

            // Must run after the invoice_id migration above: an old database
            // does not have that column when schema.sql is first applied.
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_time_entries_invoice ON time_entries(invoice_id)");

            seedSampleDataIfEmpty(conn);

            initialized = true;
        } catch (SQLException | IOException e) {
            throw new RuntimeException("Failed to initialize database at " + databaseFile, e);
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

    /**
     * Seeds a small set of realistic sample records the first time the app
     * runs against a genuinely empty database, so the UI isn't only ever
     * tested against a single placeholder client. This only fires once:
     * as soon as any client exists (including a real one the user creates),
     * this check is false on every future launch and never touches data again.
     */
    private static void seedSampleDataIfEmpty(Connection conn) {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM clients")) {
            if (rs.next() && rs.getInt(1) > 0) {
                return; // Real (or previously seeded) data already exists - never overwrite it.
            }
        } catch (SQLException e) {
            return;
        }

        try {
            conn.setAutoCommit(false);

            int avaId = insertAndReturnId(conn,
                "INSERT INTO clients (name, email, company) VALUES (?, ?, ?)",
                "Ava Thompson", "ava@brightloop.co", "Bright Loop Studio");
            int marcusId = insertAndReturnId(conn,
                "INSERT INTO clients (name, email, company) VALUES (?, ?, ?)",
                "Marcus Chen", "marcus@fernbridge.io", "Fernbridge Consulting");

            int brandProjectId = insertAndReturnId(conn,
                "INSERT INTO projects (name, client_id, status, description, estimated_hours) VALUES (?, ?, ?, ?, ?)",
                "Brand Website Redesign", avaId, "Active",
                "Full redesign of the marketing site and blog.", 40.0);
            int dashboardProjectId = insertAndReturnId(conn,
                "INSERT INTO projects (name, client_id, status, description, estimated_hours) VALUES (?, ?, ?, ?, ?)",
                "Internal Dashboard MVP", marcusId, "Active",
                "First version of the internal ops dashboard.", 60.0);

            insertTimeEntry(conn, brandProjectId, "Homepage wireframes", 3.5);
            insertTimeEntry(conn, brandProjectId, "Client feedback revisions", 2.0);
            insertTimeEntry(conn, dashboardProjectId, "Database schema planning", 4.25);

            try (PreparedStatement invoice = conn.prepareStatement(
                "INSERT INTO invoices (invoice_number, client_id, amount, issue_date, status) " +
                "VALUES (?, ?, ?, date('now', '-10 days'), 'Paid')")) {
                invoice.setString(1, "INV-SAMPLE-001");
                invoice.setInt(2, avaId);
                invoice.setDouble(3, 550.00);
                invoice.executeUpdate();
            }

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

    public static Connection getConnection() throws SQLException {
        if (!initialized) {
            initialize();
        }
        Path databaseFile = Path.of(System.getProperty(DB_PATH_PROPERTY, DEFAULT_DB_PATH)).toAbsolutePath();
        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON");
            stmt.execute("PRAGMA busy_timeout = 5000");
        }
        return conn;
    }
}
