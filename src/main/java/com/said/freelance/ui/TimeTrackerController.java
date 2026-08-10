package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Project;
import com.said.freelance.model.TimeEntry;
import com.said.freelance.util.UIUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import java.sql.*;
import java.time.LocalDate;
import java.util.Timer;
import java.util.TimerTask;

public class TimeTrackerController {
    @FXML private TableView<TimeEntry> timeTable;
    @FXML private TableColumn<TimeEntry, String> taskColumn, dateColumn;
    @FXML private TableColumn<TimeEntry, Integer> projectColumn;
    @FXML private TableColumn<TimeEntry, Double> hoursColumn;
    @FXML private TableColumn<TimeEntry, String> billableColumn;

    @FXML private TextField taskField;
    @FXML private TextArea notesAreaField;
    @FXML private ComboBox<Project> projectField;
    @FXML private CheckBox  billableToggleField;

    @FXML private Label stopwatchTimerLabel;
    @FXML private Button startStopwatchBtn;

    // Live Stopwatch State Engine Attributes
    private Timer trackingEngineTimer;
    private long totalElapsedSeconds = 0;
    private boolean isTimerRunning = false;

    @FXML 
    public void initialize() {
        taskColumn.setCellValueFactory(new PropertyValueFactory<>("task"));
        projectColumn.setCellValueFactory(new PropertyValueFactory<>("projectId"));
        hoursColumn.setCellValueFactory(new PropertyValueFactory<>("hours"));
        dateColumn.setCellValueFactory(new PropertyValueFactory<>("date"));
        
        billableColumn.setCellValueFactory(cellData -> {
            TimeEntry e = cellData.getValue();
            String status = e.isBillable() ? "Yes" : "No";
            if (e.isBilled()) status += " (Invoiced)";
            return new SimpleStringProperty(status);
        });
        
        new Thread(this::loadInitialDataBackground).start();
    }

    private void loadInitialDataBackground() {
        ObservableList<Project> projects = FXCollections.observableArrayList();
        ObservableList<TimeEntry> entries = FXCollections.observableArrayList();

        try (Connection conn = DatabaseConnection.getConnection()) {
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM projects WHERE status = 'Active' ORDER BY project_name")) {
                while (rs.next()) {
                    projects.add(new Project(rs.getInt("id"), rs.getString("project_name"), rs.getInt("client_id"), rs.getString("description"), rs.getString("start_date"), rs.getString("due_date"), rs.getDouble("estimated_hours"), rs.getDouble("progress_percentage"), rs.getString("status")));
                }
            }
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM time_entries ORDER BY date DESC, id DESC")) {
                while (rs.next()) {
                    entries.add(new TimeEntry(
                        rs.getInt("id"), rs.getString("task"), rs.getInt("project_id"),
                        rs.getDouble("hours"), rs.getString("date"), rs.getString("notes"),
                        rs.getInt("is_billable") == 1, rs.getInt("billed") == 1
                    ));
                }
            }
            Platform.runLater(() -> {
                projectField.setItems(projects);
                timeTable.setItems(entries);
            });
        } catch (Exception e) {
            Platform.runLater(() -> UIUtils.showDatabaseError("load studio properties", e));
        }
    }

    @FXML
    private void handleToggleStopwatch() {
        if (!isTimerRunning) {
            // Validation Before Firing Stopwatch
            if (taskField.getText().isBlank() || projectField.getValue() == null) {
                UIUtils.showError("Required Fields Missing", "Select a project and provide a task definition before tracking.");
                return;
            }
            isTimerRunning = true;
            startStopwatchBtn.setText("Stop & Log Time");
            startStopwatchBtn.setStyle("-fx-background-color: #E11D48; -fx-text-fill: white;");
            totalElapsedSeconds = 0;

            trackingEngineTimer = new Timer(true);
            trackingEngineTimer.scheduleAtFixedRate(new TimerTask() {
                @Override
                public void run() {
                    totalElapsedSeconds++;
                    long hours = totalElapsedSeconds / 3600;
                    long minutes = (totalElapsedSeconds % 3600) / 60;
                    long seconds = totalElapsedSeconds % 60;
                    String formattedTime = String.format("%02d:%02d:%02d", hours, minutes, seconds);
                    Platform.runLater(() -> stopwatchTimerLabel.setText(formattedTime));
                }
            }, 1000, 1000);
        } else {
            // Halt Engine & Commit Session Hours
            isTimerRunning = false;
            startStopwatchBtn.setText("Start Timer");
            startStopwatchBtn.setStyle(null);
            if (trackingEngineTimer != null) trackingEngineTimer.cancel();

            double computedHours = totalElapsedSeconds / 3600.0;
            if (computedHours < 0.001) computedHours = 0.01; // Minimum rounding lower bound

            saveTimeRecord(taskField.getText().trim(), projectField.getValue().getId(), computedHours, notesAreaField.getText().trim(), billableToggleField.isSelected());
            
            taskField.clear();
            notesAreaField.clear();
            stopwatchTimerLabel.setText("00:00:00");
        }
    }

    @FXML
    private void handleLogManualEntry() {
        TextInputDialog dialog = new TextInputDialog("1.0");
        dialog.setTitle("Manual Session Entry");
        dialog.setHeaderText("Log Manual Session Duration");
        dialog.setContentText("Enter accurate session length in hours (e.g. 2.5):");
        dialog.showAndWait().ifPresent(inputString -> {
            try {
                double hours = UIUtils.parseSafeDouble(inputString, "Hours");
                if (hours <= 0 || projectField.getValue() == null || taskField.getText().isBlank()) {
                    UIUtils.showError("Invalid Entry Data", "Verify task descriptions, valid durations, and target projects.");
                    return;
                }
                saveTimeRecord(taskField.getText().trim(), projectField.getValue().getId(), hours, notesAreaField.getText().trim(), billableToggleField.isSelected());
                taskField.clear();
                notesAreaField.clear();
            } catch (Exception ignored) {}
        });
    }

    private void saveTimeRecord(String task, int projectId, double hours, String notes, boolean isBillable) {
        String query = "INSERT INTO time_entries (task, project_id, hours, date, notes, is_billable, billed) VALUES (?, ?, ?, ?, ?, ?, 0)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setString(1, task);
            pstmt.setInt(2, projectId);
            pstmt.setDouble(3, hours);
            pstmt.setString(4, LocalDate.now().toString());
            pstmt.setString(5, notes);
            pstmt.setInt(6, isBillable ? 1 : 0);
            pstmt.executeUpdate();
            new Thread(this::loadInitialDataBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("append time record log entry", e);
        }
    }

    @FXML 
    private void handleDeleteTimeEntry() {
        TimeEntry selected = timeTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Selection Missing", "Please select a time log cell from the overview table.");
            return;
        }
        if (selected.isBilled()) {
            UIUtils.showError("Delete Blocked", "This entry has already been processed on an issued invoice.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement delete = conn.prepareStatement("DELETE FROM time_entries WHERE id = ?")) {
            delete.setInt(1, selected.getId());
            delete.executeUpdate();
            new Thread(this::loadInitialDataBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("clear tracking ledger entry", e);
        }
    }
}