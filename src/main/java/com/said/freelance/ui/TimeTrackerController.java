package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Project;
import com.said.freelance.model.TimeEntry;
import com.said.freelance.util.UIUtils;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import java.sql.*;
import java.time.LocalDate;

public class TimeTrackerController {
    @FXML private TableView<TimeEntry> timeTable;
    @FXML private TableColumn<TimeEntry, String> taskColumn, dateColumn;
    @FXML private TableColumn<TimeEntry, Integer> projectColumn;
    @FXML private TableColumn<TimeEntry, Double> hoursColumn;
    @FXML private TextField taskField, hoursField;
    @FXML private ComboBox<Project> projectField;

    @FXML 
    public void initialize() {
        taskColumn.setCellValueFactory(new PropertyValueFactory<>("task"));
        projectColumn.setCellValueFactory(new PropertyValueFactory<>("projectId"));
        hoursColumn.setCellValueFactory(new PropertyValueFactory<>("hours"));
        dateColumn.setCellValueFactory(new PropertyValueFactory<>("date"));
        
        new Thread(this::loadInitialDataBackground).start();
    }

    private void loadInitialDataBackground() {
        ObservableList<Project> projects = FXCollections.observableArrayList();
        ObservableList<TimeEntry> entries = FXCollections.observableArrayList();

        try (Connection conn = DatabaseConnection.getConnection()) {
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM projects WHERE status = 'Active' ORDER BY project_name")) {
                while (rs.next()) {
                    projects.add(new Project(rs.getInt("id"), rs.getString("project_name"), rs.getInt("client_id"), rs.getDouble("budget"), rs.getString("status")));
                }
            }
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM time_entries ORDER BY date DESC, id DESC")) {
                while (rs.next()) {
                    entries.add(new TimeEntry(
                        rs.getInt("id"),
                        rs.getString("task"),
                        rs.getInt("project_id"),
                        rs.getDouble("hours"),
                        rs.getString("date"),
                        rs.getInt("billed") == 1
                    ));
                }
            }

            Platform.runLater(() -> {
                projectField.setItems(projects);
                timeTable.setItems(entries);
            });
        } catch (Exception e) {
            Platform.runLater(() -> UIUtils.showDatabaseError("load time tracking space", e));
        }
    }

    @FXML 
    private void handleLogTime() {
        if (taskField.getText().isBlank()) {
            UIUtils.showError("Missing Input", "Task description is required.");
            return;
        }
        Project selectedProject = projectField.getValue();
        if (selectedProject == null) {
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
                     "INSERT INTO time_entries (task, project_id, hours, date, billed) VALUES (?, ?, ?, ?, 0)")) {
                pstmt.setString(1, taskField.getText().trim());
                pstmt.setInt(2, selectedProject.getId());
                pstmt.setDouble(3, hours);
                pstmt.setString(4, LocalDate.now().toString());
                pstmt.executeUpdate();
                
                taskField.clear();
                projectField.getSelectionModel().clearSelection();
                hoursField.clear();
                new Thread(this::loadInitialDataBackground).start();
            }
        } catch (NumberFormatException ignored) {
        } catch (Exception e) {
            UIUtils.showDatabaseError("log time entry", e);
        }
    }

    @FXML 
    private void handleDeleteTimeEntry() {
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
            new Thread(this::loadInitialDataBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("delete time entry", e);
        }
    }
}