package com.said.freelance.dao;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/** Shared helpers for tests that need a throwaway SQLite database. */
final class TestDatabase {

    private TestDatabase() {}

    static void useFreshDatabase(Path tempDir) {
        Path database = tempDir.resolve("test-" + UUID.randomUUID() + ".db");
        System.setProperty("freelance.db.path", database.toString());
        System.setProperty("freelance.db.seedSampleData", "false");
        DatabaseConnection.resetForTests();
        DatabaseConnection.initialize();
    }

    static int insertClient(String name) throws SQLException {
        return insert("INSERT INTO clients (name) VALUES (?)", name);
    }

    static int insertProject(int clientId, String name) throws SQLException {
        return insert("INSERT INTO projects (name, client_id, status) VALUES (?, ?, 'Active')", name, clientId);
    }

    static int insertTimeEntry(int projectId, String description, double hours) throws SQLException {
        return insert("INSERT INTO time_entries (project_id, task_description, duration_hours) VALUES (?, ?, ?)",
            projectId, description, hours);
    }

    static int insertInvoice(String invoiceNumber, int clientId, double amount, String status) throws SQLException {
        return insert("INSERT INTO invoices (invoice_number, client_id, amount, issue_date, status) " +
                "VALUES (?, ?, ?, '2026-01-01', ?)",
            invoiceNumber, clientId, amount, status);
    }

    static int insert(String sql, Object... values) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            for (int i = 0; i < values.length; i++) {
                stmt.setObject(i + 1, values[i]);
            }
            stmt.executeUpdate();
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("No generated key for: " + sql);
                return keys.getInt(1);
            }
        }
    }

    static void execute(String sql, Object... values) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                stmt.setObject(i + 1, values[i]);
            }
            stmt.executeUpdate();
        }
    }

    static String queryString(String sql, Object... values) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                stmt.setObject(i + 1, values[i]);
            }
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    static int queryInt(String sql, Object... values) throws SQLException {
        String value = queryString(sql, values);
        return value == null ? 0 : Integer.parseInt(value);
    }

    static double queryDouble(String sql, Object... values) throws SQLException {
        String value = queryString(sql, values);
        return value == null ? 0 : Double.parseDouble(value);
    }
}
