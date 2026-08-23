package com.said.freelance.dao;

import com.said.freelance.model.TimeSuggestion;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps tracker output out of the billable time ledger until the freelancer
 * reviews it. Approving a suggestion copies it into time_entries and marks
 * the suggestion approved in the same transaction.
 */
public class TimeSuggestionDao {

    private static final String ENSURE_TABLE_SQL =
        "CREATE TABLE IF NOT EXISTS time_suggestions (" +
        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
        "project_id INTEGER, " +
        "source_window TEXT NOT NULL, " +
        "suggested_description TEXT, " +
        "duration_hours REAL NOT NULL CHECK(duration_hours > 0), " +
        "started_at DATETIME NOT NULL, " +
        "ended_at DATETIME NOT NULL, " +
        "status TEXT NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING', 'APPROVED', 'DISCARDED')), " +
        "reviewed_at DATETIME, " +
        "approved_time_entry_id INTEGER, " +
        "created_at DATETIME DEFAULT CURRENT_TIMESTAMP, " +
        "FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE SET NULL, " +
        "FOREIGN KEY(approved_time_entry_id) REFERENCES time_entries(id) ON DELETE SET NULL)";

    public void ensureSchema() {
        try (Connection conn = DatabaseConnection.getConnection(); Statement statement = conn.createStatement()) {
            statement.execute(ENSURE_TABLE_SQL);
            statement.execute("CREATE INDEX IF NOT EXISTS idx_time_suggestions_pending ON time_suggestions(status, ended_at DESC)");
        } catch (SQLException e) {
            System.err.println("TimeSuggestionDao.ensureSchema: " + e.getMessage());
        }
    }

    public List<TimeSuggestion> getPending() {
        List<TimeSuggestion> suggestions = new ArrayList<>();
        String sql = "SELECT s.*, p.name AS project_name FROM time_suggestions s " +
                     "LEFT JOIN projects p ON p.id = s.project_id " +
                     "WHERE s.status = 'PENDING' ORDER BY s.ended_at DESC";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement statement = conn.prepareStatement(sql);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                int rawProjectId = rows.getInt("project_id");
                Integer projectId = rows.wasNull() ? null : rawProjectId;
                TimeSuggestion suggestion = new TimeSuggestion(
                    rows.getInt("id"), projectId, rows.getString("source_window"),
                    rows.getString("suggested_description"), rows.getDouble("duration_hours"),
                    rows.getString("started_at"), rows.getString("ended_at")
                );
                suggestion.setProjectName(rows.getString("project_name"));
                suggestions.add(suggestion);
            }
        } catch (SQLException e) {
            System.err.println("TimeSuggestionDao.getPending: " + e.getMessage());
        }
        return suggestions;
    }

    public boolean approve(int suggestionId, int projectId, String description) {
        String select = "SELECT duration_hours, ended_at FROM time_suggestions WHERE id = ? AND status = 'PENDING'";
        String insert = "INSERT INTO time_entries (project_id, task_description, duration_hours, created_at) VALUES (?, ?, ?, ?)";
        String update = "UPDATE time_suggestions SET project_id = ?, suggested_description = ?, status = 'APPROVED', " +
                        "reviewed_at = CURRENT_TIMESTAMP, approved_time_entry_id = ? WHERE id = ? AND status = 'PENDING'";

        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                double duration;
                String recordedAt;
                try (PreparedStatement statement = conn.prepareStatement(select)) {
                    statement.setInt(1, suggestionId);
                    try (ResultSet rows = statement.executeQuery()) {
                        if (!rows.next()) {
                            conn.rollback();
                            return false;
                        }
                        duration = rows.getDouble("duration_hours");
                        recordedAt = rows.getString("ended_at");
                    }
                }

                int timeEntryId;
                try (PreparedStatement statement = conn.prepareStatement(insert, Statement.RETURN_GENERATED_KEYS)) {
                    statement.setInt(1, projectId);
                    statement.setString(2, description == null || description.isBlank() ? "Approved time suggestion" : description.trim());
                    statement.setDouble(3, duration);
                    statement.setString(4, recordedAt);
                    statement.executeUpdate();
                    try (ResultSet keys = statement.getGeneratedKeys()) {
                        if (!keys.next()) throw new SQLException("No ID returned for approved time entry");
                        timeEntryId = keys.getInt(1);
                    }
                }

                try (PreparedStatement statement = conn.prepareStatement(update)) {
                    statement.setInt(1, projectId);
                    statement.setString(2, description == null ? "" : description.trim());
                    statement.setInt(3, timeEntryId);
                    statement.setInt(4, suggestionId);
                    if (statement.executeUpdate() != 1) {
                        throw new SQLException("Suggestion was already reviewed");
                    }
                }

                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            System.err.println("TimeSuggestionDao.approve: " + e.getMessage());
            return false;
        }
    }

    public boolean discard(int suggestionId) {
        String sql = "UPDATE time_suggestions SET status = 'DISCARDED', reviewed_at = CURRENT_TIMESTAMP " +
                     "WHERE id = ? AND status = 'PENDING'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setInt(1, suggestionId);
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            System.err.println("TimeSuggestionDao.discard: " + e.getMessage());
            return false;
        }
    }
}
