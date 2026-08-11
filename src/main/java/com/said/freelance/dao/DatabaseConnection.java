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

            try (InputStream is = DatabaseConnection.class.getResourceAsStream("/schema.sql")) {
                if (is == null) {
                    throw new IOException("schema.sql not found on classpath");
                }
                String sql = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                for (String statement : sql.split(";")) {
                    String trimmed = statement.trim();
                    if (!trimmed.isEmpty()) {
                        stmt.execute(trimmed);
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

            initialized = true;
        } catch (SQLException | IOException e) {
            throw new RuntimeException("Failed to initialize database", e);
        }
    }

    public static Connection getConnection() throws SQLException {
        if (!initialized) {
            initialize();
        }
        Connection conn = DriverManager.getConnection(DB_URL);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON");
        }
        return conn;
    }
}
