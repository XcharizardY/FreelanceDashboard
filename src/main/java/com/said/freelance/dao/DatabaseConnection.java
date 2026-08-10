package com.said.freelance.dao;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.io.File;

public class DatabaseConnection {
    // Points to the data folder at the root of your project
    private static final String DB_URL = "jdbc:sqlite:data/freelance.db";

    public static Connection getConnection() throws SQLException {
        // Ensure the data directory exists before trying to connect
        File dataDir = new File("data");
        if (!dataDir.exists()) {
            dataDir.mkdirs();
        }
        return DriverManager.getConnection(DB_URL);
    }
}