package com.said.freelance.dao;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseConnection {
    private static final String URL = "jdbc:sqlite:freelance.db";

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(URL);
    }

    public static void initializeDatabase() {
        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {

            stmt.execute("CREATE TABLE IF NOT EXISTS clients (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT NOT NULL, " +
                    "email TEXT, " +
                    "company TEXT, " +
                    "hourly_rate REAL DEFAULT 0.0)");

            stmt.execute("CREATE TABLE IF NOT EXISTS projects (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "project_name TEXT NOT NULL, " +
                    "client_name TEXT NOT NULL, " +
                    "budget REAL DEFAULT 0.0, " +
                    "status TEXT DEFAULT 'Active')");

            stmt.execute("CREATE TABLE IF NOT EXISTS time_entries (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "task TEXT NOT NULL, " +
                    "project TEXT NOT NULL, " +
                    "hours REAL DEFAULT 0.0, " +
                    "date TEXT NOT NULL, " +
                    "billed INTEGER DEFAULT 0)");

            stmt.execute("CREATE TABLE IF NOT EXISTS invoices (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "client_name TEXT NOT NULL, " +
                    "amount REAL DEFAULT 0.0, " +
                    "status TEXT DEFAULT 'Pending')");

            migrateSchema(conn);

            System.out.println("Database tables verified/initialized successfully.");

        } catch (SQLException e) {
            throw new RuntimeException(
                    "Failed to initialize the database at '" + URL + "'. " +
                    "Check that the app has write access to its working directory.", e);
        }
    }

    /** Adds columns introduced after the initial release without breaking existing databases. */
    private static void migrateSchema(Connection conn) throws SQLException {
        if (!columnExists(conn, "time_entries", "billed")) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("ALTER TABLE time_entries ADD COLUMN billed INTEGER DEFAULT 0");
            }
        }
    }

    private static boolean columnExists(Connection conn, String table, String column) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }
}
