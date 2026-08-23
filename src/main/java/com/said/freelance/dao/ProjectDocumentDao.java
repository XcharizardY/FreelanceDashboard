package com.said.freelance.dao;

import com.said.freelance.model.ProjectDocument;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads rows FileOrganizerStealth (the Python tray app) writes into the
 * shared freelance.db project_documents table. That table is created
 * defensively by DashboardBridge on the Python side; we mirror the same
 * "CREATE TABLE IF NOT EXISTS" here so the JavaFX app doesn't hard-depend on
 * the Python app having run first (e.g. a fresh clone, or Stealth disabled).
 */
public class ProjectDocumentDao {

    private static final String ENSURE_TABLE_SQL =
        "CREATE TABLE IF NOT EXISTS project_documents (" +
        "    id INTEGER PRIMARY KEY AUTOINCREMENT," +
        "    project_id INTEGER," +
        "    client_id INTEGER," +
        "    file_name TEXT NOT NULL," +
        "    file_path TEXT NOT NULL," +
        "    file_type TEXT," +
        "    category TEXT," +
        "    status TEXT DEFAULT 'NEW'," +
        "    created_at DATETIME DEFAULT CURRENT_TIMESTAMP," +
        "    FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE SET NULL," +
        "    FOREIGN KEY(client_id) REFERENCES clients(id) ON DELETE SET NULL" +
        ")";

    public void ensureSchema() {
        try (Connection conn = DatabaseConnection.getConnection();
             var stmt = conn.createStatement()) {
            stmt.execute(ENSURE_TABLE_SQL);
        } catch (SQLException e) {
            System.err.println("Warning: could not ensure project_documents table - " + e.getMessage());
        }
    }

    /** Documents Stealth has routed but the dashboard hasn't shown yet. */
    public List<ProjectDocument> getNewDocuments() {
        List<ProjectDocument> results = new ArrayList<>();
        String query =
            "SELECT d.*, p.name AS project_name " +
            "FROM project_documents d " +
            "LEFT JOIN projects p ON d.project_id = p.id " +
            "WHERE d.status = 'NEW' " +
            "ORDER BY d.created_at DESC";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                results.add(mapRow(rs));
            }
        } catch (SQLException e) {
            // The table may not exist yet if Stealth has never run - that's
            // expected, not a crash; just surface an empty list.
            System.err.println("ProjectDocumentDao.getNewDocuments: " + e.getMessage());
        }
        return results;
    }

    public void markProcessed(int documentId) {
        String sql = "UPDATE project_documents SET status = 'PROCESSED' WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, documentId);
            stmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("ProjectDocumentDao.markProcessed: " + e.getMessage());
        }
    }

    private ProjectDocument mapRow(ResultSet rs) throws SQLException {
        int projectId = rs.getInt("project_id");
        Integer projectIdBoxed = rs.wasNull() ? null : projectId;

        int clientId = rs.getInt("client_id");
        Integer clientIdBoxed = rs.wasNull() ? null : clientId;

        ProjectDocument doc = new ProjectDocument(
            rs.getInt("id"),
            projectIdBoxed,
            clientIdBoxed,
            rs.getString("file_name"),
            rs.getString("file_path"),
            rs.getString("file_type"),
            rs.getString("category"),
            rs.getString("status"),
            rs.getString("created_at")
        );
        doc.setProjectName(rs.getString("project_name"));
        return doc;
    }
}
