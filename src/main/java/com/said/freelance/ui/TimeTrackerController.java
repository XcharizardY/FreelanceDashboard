package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Project;
import com.said.freelance.model.TimeEntry;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.util.Duration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

public class TimeTrackerController {

    // --- UI Components ---
    @FXML private Button projectComboBox;
    @FXML private TextField taskDescField;
    @FXML private Button startStopBtn;

    @FXML private TableView<TimeEntry> timeTable;
    @FXML private TableColumn<TimeEntry, String> entryProjectCol;
    @FXML private TableColumn<TimeEntry, String> entryTaskCol;
    @FXML private TableColumn<TimeEntry, String> entryDurationCol;
    @FXML private TableColumn<TimeEntry, String> entryDateCol;

    // --- State & Data ---
    private ObservableList<Project> activeProjects = FXCollections.observableArrayList();
    private ObservableList<TimeEntry> recentEntries = FXCollections.observableArrayList();
    
    private boolean isTracking = false;
    private LocalDateTime startTime;
    private Timeline uiTimer;

    @FXML
    public void initialize() {
        // 1. Setup Table Columns (Requires standard JavaFX PropertyValueFactory matching your TimeEntry model fields)
        entryProjectCol.setCellValueFactory(new PropertyValueFactory<>("projectName"));
        entryTaskCol.setCellValueFactory(new PropertyValueFactory<>("taskDescription"));
        entryDurationCol.setCellValueFactory(new PropertyValueFactory<>("durationFormatted"));
        entryDateCol.setCellValueFactory(new PropertyValueFactory<>("dateFormatted"));

        // 2. Project dropdown is populated once projects load below (see
        // loadActiveProjects) - MenuButton-based, see UIUtils.populateDropdown
        // for why this isn't a ComboBox.

        // 3. Load Initial Data
        timeTable.setPlaceholder(new Label("No time entries yet — start a timer above to log your first one."));
        loadActiveProjects();
        loadRecentEntries();
    }

    private void loadActiveProjects() {
        activeProjects.clear();
        // Only load projects that aren't completed or cancelled
        String query = "SELECT * FROM projects WHERE status NOT IN ('Completed', 'Cancelled')";
        
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {
            
            while (rs.next()) {
                Double estHours = rs.getObject("estimated_hours") != null ? rs.getDouble("estimated_hours") : null;
                activeProjects.add(new Project(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getInt("client_id"),
                    rs.getString("status"),
                    rs.getString("description"),
                    estHours
                ));
            }
            com.said.freelance.util.UIUtils.populateDropdown(projectComboBox, activeProjects, Project::getName, null, p -> {});
            
        } catch (SQLException e) {
            showError("Could not load active projects", e.getMessage());
        }
    }

    private void loadRecentEntries() {
        recentEntries.clear();
        // JOIN with projects to get the project name for the table view
        String query = "SELECT t.*, p.name as project_name FROM time_entries t " +
                       "LEFT JOIN projects p ON t.project_id = p.id " +
                       "ORDER BY t.created_at DESC LIMIT 50";
        
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {
            
            while (rs.next()) {
                TimeEntry entry = new TimeEntry(
                    rs.getInt("id"),
                    rs.getInt("project_id"),
                    rs.getString("task_description"),
                    rs.getDouble("duration_hours"),
                    rs.getString("created_at")
                );
                // Assuming your TimeEntry model has a setter for the joined project name for UI convenience
                entry.setProjectName(rs.getString("project_name")); 
                recentEntries.add(entry);
            }
            timeTable.setItems(recentEntries);
            
        } catch (SQLException e) {
            showError("Could not load recent entries", e.getMessage());
        }
    }

    @FXML
    private void handleStartStop(ActionEvent event) {
        if (!isTracking) {
            // Validation
            Project selected = com.said.freelance.util.UIUtils.getDropdownValue(projectComboBox);
            if (selected == null) {
                com.said.freelance.util.UIUtils.showWarning("Validation", "Please select a project.");
                return;
            }

            // Start Timer
            isTracking = true;
            startTime = LocalDateTime.now();
            
            // Update UI
            startStopBtn.setText("Stop Timer (00:00:00)");
            startStopBtn.getStyleClass().remove("accent");
            startStopBtn.getStyleClass().add("btn-danger");
            projectComboBox.setDisable(true);
            taskDescField.setDisable(true);

            // Start UI clock update loop
            uiTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> updateTimerUI()));
            uiTimer.setCycleCount(Animation.INDEFINITE);
            uiTimer.play();

        } else {
            // Stop Timer
            isTracking = false;
            uiTimer.stop();
            LocalDateTime endTime = LocalDateTime.now();
            
            // Calculate hours worked
            long seconds = ChronoUnit.SECONDS.between(startTime, endTime);
            double hoursWorked = Math.max(seconds / 3600.0, 0.01); // Minimum 0.01 hours to prevent zero-logging
            
            saveTimeEntry(hoursWorked);

            // Reset UI
            startStopBtn.setText("Start Timer");
            startStopBtn.getStyleClass().remove("btn-danger");
            startStopBtn.getStyleClass().add("accent");
            projectComboBox.setDisable(false);
            taskDescField.setDisable(false);
            taskDescField.clear();
        }
    }

    private void updateTimerUI() {
        if (startTime != null) {
            long seconds = ChronoUnit.SECONDS.between(startTime, LocalDateTime.now());
            long h = seconds / 3600;
            long m = (seconds % 3600) / 60;
            long s = seconds % 60;
            startStopBtn.setText(String.format("Stop Timer (%02d:%02d:%02d)", h, m, s));
        }
    }

    private void saveTimeEntry(double hoursWorked) {
        Project selectedProject = com.said.freelance.util.UIUtils.getDropdownValue(projectComboBox);
        String task = taskDescField.getText();
        // NOTE: deliberately local time, not UTC, despite the schema's
        // CURRENT_TIMESTAMP default being UTC-evaluated. Tried switching
        // this to UTC for consistency, but TimeEntry.getDateFormatted()
        // just takes the raw stored string's first 10 characters with no
        // timezone conversion back to local for display - so UTC storage
        // would make late-night entries show under the wrong calendar date
        // in the Recent Entries table. That's a real, visible regression
        // for a benefit that's purely theoretical: nothing in this app
        // ever relies on the schema default, since every insert already
        // supplies its own timestamp explicitly.
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));

        String query = "INSERT INTO time_entries (project_id, task_description, duration_hours, created_at) VALUES (?, ?, ?, ?)";
        
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            
            pstmt.setInt(1, selectedProject.getId());
            pstmt.setString(2, (task == null || task.isBlank()) ? "General Work" : task);
            pstmt.setDouble(3, hoursWorked);
            pstmt.setString(4, timestamp);
            pstmt.executeUpdate();
            
            // Refresh table
            loadRecentEntries();
            
        } catch (SQLException e) {
            showError("Could not save time entry", e.getMessage());
        }
    }

    private void showError(String title, String message) {
        com.said.freelance.util.UIUtils.showError(title, message);
    }
}