package com.said.freelance.dao;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseConnection {
    private static final String DB_URL = "jdbc:sqlite:data/freelance.db";
    private static boolean initialized = false;

    public static void initialize() {
        if (initialized) return;

        File dataDir = new File("data");
        if (!dataDir.exists()) {
            dataDir.mkdirs();
        }

        try (Connection conn = DriverManager.getConnection(DB_URL);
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
            try {
                stmt.execute("ALTER TABLE time_entries ADD COLUMN invoice_id INTEGER DEFAULT NULL REFERENCES invoices(id) ON DELETE SET NULL");
            } catch (SQLException alreadyExists) {
                // Column already present from a prior run - expected after the first migration.
            }

            // Same pattern for estimated_hours on projects.
            try {
                stmt.execute("ALTER TABLE projects ADD COLUMN estimated_hours REAL DEFAULT NULL");
            } catch (SQLException alreadyExists) {
                // Column already present from a prior run - expected after the first migration.
            }

            seedSampleDataIfEmpty(stmt);

            initialized = true;
        } catch (SQLException | IOException e) {
            throw new RuntimeException("Failed to initialize database", e);
        }
    }

    /**
     * Seeds a small set of realistic sample records the first time the app
     * runs against a genuinely empty database, so the UI isn't only ever
     * tested against a single placeholder client. This only fires once:
     * as soon as any client exists (including a real one the user creates),
     * this check is false on every future launch and never touches data again.
     */
    private static void seedSampleDataIfEmpty(Statement stmt) {
        try (var rs = stmt.executeQuery("SELECT COUNT(*) FROM clients")) {
            if (rs.next() && rs.getInt(1) > 0) {
                return; // Real (or previously seeded) data already exists - never overwrite it.
            }
        } catch (SQLException e) {
            return;
        }

        try {
            stmt.execute("INSERT INTO clients (name, email, company) VALUES " +
                "('Ava Thompson', 'ava@brightloop.co', 'Bright Loop Studio'), " +
                "('Marcus Chen', 'marcus@fernbridge.io', 'Fernbridge Consulting')");

            stmt.execute("INSERT INTO projects (name, client_id, status, description, estimated_hours) VALUES " +
                "('Brand Website Redesign', 1, 'Active', 'Full redesign of the marketing site and blog.', 40), " +
                "('Internal Dashboard MVP', 2, 'Active', 'First version of the internal ops dashboard.', 60)");

            stmt.execute("INSERT INTO time_entries (project_id, task_description, duration_hours) VALUES " +
                "(1, 'Homepage wireframes', 3.5), " +
                "(1, 'Client feedback revisions', 2.0), " +
                "(2, 'Database schema planning', 4.25)");

            stmt.execute("INSERT INTO invoices (invoice_number, client_id, amount, issue_date, status) VALUES " +
                "('INV-SAMPLE-001', 1, 550.00, date('now', '-10 days'), 'Paid')");
        } catch (SQLException e) {
            // Non-fatal: a failed seed just means an emptier app on first run, not a broken one.
            System.err.println("Warning: could not seed sample data - " + e.getMessage());
        }
    }

    public static Connection getConnection() throws SQLException {
        if (!initialized) {
            initialize();
        }
        Connection conn = DriverManager.getConnection(DB_URL);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON");
            stmt.execute("PRAGMA busy_timeout = 5000");
        }
        return conn;
    }
}
