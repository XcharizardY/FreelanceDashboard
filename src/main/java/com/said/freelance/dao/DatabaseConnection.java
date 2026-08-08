package com.said.freelance.dao;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseConnection {
    private static final String DB_NAME = "freelance.db";
    private static String cachedUrl = null;

    public static String getDatabasePath() {
        String userHome = System.getProperty("user.home");
        String os = System.getProperty("os.name").toLowerCase();
        File appDataDir;

        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            appDataDir = new File(appData != null ? appData : userHome, "FreelanceDashboard");
        } else if (os.contains("mac")) {
            appDataDir = new File(userHome, "Library/Application Support/FreelanceDashboard");
        } else {
            appDataDir = new File(userHome, ".local/share/FreelanceDashboard");
        }

        if (!appDataDir.exists()) {
            appDataDir.mkdirs();
        }
        return new File(appDataDir, DB_NAME).getAbsolutePath();
    }

    public static Connection getConnection() throws SQLException {
        if (cachedUrl == null) {
            cachedUrl = "jdbc:sqlite:" + getDatabasePath();
        }
        Connection conn = DriverManager.getConnection(cachedUrl);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON;");
        }
        return conn;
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
                    "client_id INTEGER NOT NULL, " +
                    "budget REAL DEFAULT 0.0, " +
                    "status TEXT DEFAULT 'Active', " +
                    "FOREIGN KEY (client_id) REFERENCES clients(id) ON DELETE RESTRICT)");

            stmt.execute("CREATE TABLE IF NOT EXISTS time_entries (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "task TEXT NOT NULL, " +
                    "project_id INTEGER NOT NULL, " +
                    "hours REAL DEFAULT 0.0, " +
                    "date TEXT NOT NULL, " +
                    "billed INTEGER DEFAULT 0, " +
                    "FOREIGN KEY (project_id) REFERENCES projects(id) ON DELETE CASCADE)");

            stmt.execute("CREATE TABLE IF NOT EXISTS invoices (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "client_id INTEGER NOT NULL, " +
                    "amount REAL DEFAULT 0.0, " +
                    "status TEXT DEFAULT 'Draft', " +
                    "date_created TEXT NOT NULL, " +
                    "FOREIGN KEY (client_id) REFERENCES clients(id) ON DELETE RESTRICT)");

            migrateSchema(conn);

        } catch (SQLException e) {
            throw new RuntimeException("Failed to safely prepare systemic relational database layout.", e);
        }
    }

    private static void migrateSchema(Connection conn) throws SQLException {
        if (!columnExists(conn, "invoices", "date_created")) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("ALTER TABLE invoices ADD COLUMN date_created TEXT DEFAULT ''");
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