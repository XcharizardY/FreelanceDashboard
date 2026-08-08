package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.TimeEntry;
import com.said.freelance.util.UIUtils;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import java.sql.*;
import java.time.LocalDate;

public class TimeTrackerController {
    @FXML private TableView<TimeEntry> timeTable;
    @FXML private TableColumn<TimeEntry, String> taskColumn, projectColumn, dateColumn;
    @FXML private TableColumn<TimeEntry, Double> hoursColumn;
    @FXML private TextField taskField, hoursField;
    @FXML private ComboBox<String> projectField;

    @FXML public void initialize() {
        taskColumn.setCellValueFactory(new PropertyValueFactory<>("task"));
        projectColumn.setCellValueFactory(new PropertyValueFactory<>("project"));
        hoursColumn.setCellValueFactory(new PropertyValueFactory<>("hours"));
        dateColumn.setCellValueFactory(new PropertyValueFactory<>("date"));
        loadProjectNames();
        loadData();
    }

    private void loadProjectNames() {
        ObservableList<String> names = FXCollections.observableArrayList();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery(
                     "SELECT project_name FROM projects WHERE status = 'Active' ORDER BY project_name")) {
            while (rs.next()) {
                names.add(rs.getString("project_name"));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("load project list", e);
        }
        projectField.setItems(names);
    }

    private void loadData() {
        ObservableList<TimeEntry> entries = FXCollections.observableArrayList();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery(
                     "SELECT * FROM time_entries ORDER BY date DESC, id DESC")) {
            while (rs.next()) {
                entries.add(new TimeEntry(
                        rs.getInt("id"),
                        rs.getString("task"),
                        rs.getString("project"),
                        rs.getDouble("hours"),
                        rs.getString("date"),
                        rs.getInt("billed") == 1));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("load time entries", e);
        }
        timeTable.setItems(entries);
    }

    @FXML private void handleLogTime() {
        if (taskField.getText().isBlank()) {
            UIUtils.showError("Missing Input", "Task description is required.");
            return;
        }
        String projectName = projectField.getValue();
        if (projectName == null || projectName.isBlank()) {
            UIUtils.showError("Missing Input", "Select a project from the list.");
            return;
        }
        try {
            double hours = UIUtils.parseSafeDouble(hoursField.getText(), "Hours");
            if (hours <= 0) {
                UIUtils.showError("Invalid Input", "Hours must be greater than zero.");
                return;
            }
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(
                         "INSERT INTO time_entries (task, project, hours, date, billed) VALUES (?, ?, ?, ?, 0)")) {
                pstmt.setString(1, taskField.getText().trim());
                pstmt.setString(2, projectName);
                pstmt.setDouble(3, hours);
                pstmt.setString(4, LocalDate.now().toString());
                pstmt.executeUpdate();
                taskField.clear();
                projectField.getSelectionModel().clearSelection();
                hoursField.clear();
                loadData();
            }
        } catch (NumberFormatException ignored) {
        } catch (Exception e) {
            UIUtils.showDatabaseError("log time entry", e);
        }
    }

    @FXML private void handleDeleteTimeEntry() {
        TimeEntry selected = timeTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Delete Failed", "Select a time entry from the table first.");
            return;
        }
        if (selected.isBilled()) {
            UIUtils.showError("Delete Blocked", "This entry is already billed and cannot be deleted.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement delete = conn.prepareStatement("DELETE FROM time_entries WHERE id = ?")) {
            delete.setInt(1, selected.getId());
            delete.executeUpdate();
            loadData();
        } catch (Exception e) {
            UIUtils.showDatabaseError("delete time entry", e);
        }
    }
}
