package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.dao.TimeSuggestionDao;
import com.said.freelance.model.Project;
import com.said.freelance.model.TimeEntry;
import com.said.freelance.model.TimeSuggestion;
import com.said.freelance.util.UIUtils;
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

    @FXML private TableView<TimeSuggestion> suggestionTable;
    @FXML private TableColumn<TimeSuggestion, String> suggestionProjectCol;
    @FXML private TableColumn<TimeSuggestion, String> suggestionWindowCol;
    @FXML private TableColumn<TimeSuggestion, String> suggestionDurationCol;
    @FXML private TableColumn<TimeSuggestion, String> suggestionDescriptionCol;
    @FXML private TableColumn<TimeSuggestion, String> suggestionCapturedCol;
    @FXML private Button suggestionProjectComboBox;
    @FXML private TextField suggestionDescriptionField;
    @FXML private Label suggestionSelectionLabel;

    // --- State & Data ---
    /** Selectable in the tracker: projects that are not Completed/Cancelled. */
    private ObservableList<Project> activeProjects = FXCollections.observableArrayList();
    /** Every project, so suggestions captured under a finished project still resolve. */
    private ObservableList<Project> allProjects = FXCollections.observableArrayList();
    private ObservableList<TimeEntry> recentEntries = FXCollections.observableArrayList();
    private ObservableList<TimeSuggestion> pendingSuggestions = FXCollections.observableArrayList();
    private final TimeSuggestionDao timeSuggestionDao = new TimeSuggestionDao();
    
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
        suggestionProjectCol.setCellValueFactory(new PropertyValueFactory<>("projectName"));
        suggestionWindowCol.setCellValueFactory(new PropertyValueFactory<>("sourceWindow"));
        suggestionDurationCol.setCellValueFactory(new PropertyValueFactory<>("durationFormatted"));
        suggestionDescriptionCol.setCellValueFactory(new PropertyValueFactory<>("suggestedDescription"));
        suggestionCapturedCol.setCellValueFactory(new PropertyValueFactory<>("capturedAtFormatted"));

        // 2. Project dropdown is populated once projects load below (see
        // loadActiveProjects) - MenuButton-based, see UIUtils.populateDropdown
        // for why this isn't a ComboBox.

        // 3. Load Initial Data
        timeTable.setPlaceholder(new Label("No time entries yet — start a timer above to log your first one."));
        suggestionTable.setPlaceholder(new Label("No suggestions waiting for review."));
        suggestionTable.getSelectionModel().selectedItemProperty().addListener((obs, previous, selected) -> populateSuggestionEditor(selected));
        timeSuggestionDao.ensureSchema();

        // The dashboard swaps this view out by removing its root from the
        // scene. Stop the clock when that happens instead of leaving an
        // orphaned Timeline running and silently losing the elapsed time.
        timeTable.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null && isTracking) {
                stopTimerAndSave();
            }
        });

        loadActiveProjects();
        loadRecentEntries();
        loadPendingSuggestions();
    }

    private void loadActiveProjects() {
        // Remember the current selections: refreshing the inbox while a timer
        // is running must not reset the (disabled) project button.
        Project previousActive = UIUtils.getDropdownValue(projectComboBox);
        Project previousSuggestion = UIUtils.getDropdownValue(suggestionProjectComboBox);

        activeProjects.clear();
        allProjects.clear();

        String query = "SELECT * FROM projects ORDER BY name COLLATE NOCASE";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {

            while (rs.next()) {
                Double estHours = rs.getObject("estimated_hours") != null ? rs.getDouble("estimated_hours") : null;
                Project project = new Project(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getInt("client_id"),
                    rs.getString("status"),
                    rs.getString("description"),
                    estHours
                );
                allProjects.add(project);

                String status = project.getStatus();
                if (!"Completed".equalsIgnoreCase(status) && !"Cancelled".equalsIgnoreCase(status)) {
                    activeProjects.add(project);
                }
            }

            UIUtils.populateDropdown(projectComboBox, activeProjects, Project::getName,
                findProjectById(activeProjects, previousActive), p -> {});
            // Suggestions may belong to a project that has since been
            // completed/cancelled, so this dropdown offers every project.
            UIUtils.populateDropdown(suggestionProjectComboBox, allProjects, Project::getName,
                findProjectById(allProjects, previousSuggestion), p -> {});

        } catch (SQLException e) {
            showError("Could not load projects", e.getMessage());
        }
    }

    private Project findProjectById(ObservableList<Project> projects, Project previous) {
        if (previous == null) return null;
        for (Project project : projects) {
            if (project.getId() == previous.getId()) {
                return project;
            }
        }
        return null;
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

    /** Refreshes only pending tracker proposals; approved and discarded rows stay auditable in SQLite. */
    private void loadPendingSuggestions() {
        pendingSuggestions.setAll(timeSuggestionDao.getPending());
        suggestionTable.setItems(pendingSuggestions);
        clearSuggestionEditor();
    }

    private void populateSuggestionEditor(TimeSuggestion suggestion) {
        if (suggestion == null) {
            clearSuggestionEditor();
            return;
        }

        suggestionDescriptionField.setText(suggestion.getSuggestedDescription());
        Project match = null;
        if (suggestion.getProjectId() != null) {
            for (Project project : allProjects) {
                if (project.getId() == suggestion.getProjectId()) {
                    match = project;
                    break;
                }
            }
        }
        if (match == null) {
            UIUtils.clearDropdown(suggestionProjectComboBox);
        } else {
            suggestionProjectComboBox.setText(match.getName());
            suggestionProjectComboBox.setUserData(match);
        }
        suggestionSelectionLabel.setText(String.format("%s  |  %s  |  %s", suggestion.getDurationFormatted(),
            suggestion.getCapturedAtFormatted(), suggestion.getSourceWindow()));
    }

    private void clearSuggestionEditor() {
        if (suggestionTable != null) suggestionTable.getSelectionModel().clearSelection();
        if (suggestionDescriptionField != null) suggestionDescriptionField.clear();
        if (suggestionProjectComboBox != null) UIUtils.clearDropdown(suggestionProjectComboBox);
        if (suggestionSelectionLabel != null) suggestionSelectionLabel.setText("Select a suggestion to review it.");
    }

    @FXML
    private void handleRefreshInbox(ActionEvent event) {
        loadActiveProjects();
        loadPendingSuggestions();
    }

    @FXML
    private void handleApproveSuggestion(ActionEvent event) {
        TimeSuggestion selected = suggestionTable.getSelectionModel().getSelectedItem();
        Project project = UIUtils.getDropdownValue(suggestionProjectComboBox);
        if (selected == null) {
            UIUtils.showWarning("Select a suggestion", "Choose a suggested time block to approve.");
            return;
        }
        if (project == null) {
            UIUtils.showWarning("Project required", "Choose the project that should receive this time entry.");
            return;
        }

        if (!timeSuggestionDao.approve(selected.getId(), project.getId(), suggestionDescriptionField.getText())) {
            showError("Could not approve suggestion", "It may have already been reviewed. Refresh the inbox and try again.");
            return;
        }
        loadRecentEntries();
        loadPendingSuggestions();
    }

    @FXML
    private void handleDiscardSuggestion(ActionEvent event) {
        TimeSuggestion selected = suggestionTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showWarning("Select a suggestion", "Choose a suggested time block to discard.");
            return;
        }
        if (!timeSuggestionDao.discard(selected.getId())) {
            showError("Could not discard suggestion", "It may have already been reviewed. Refresh the inbox and try again.");
            return;
        }
        loadPendingSuggestions();
    }

    @FXML
    private void handleStartStop(ActionEvent event) {
        if (!isTracking) {
            // Validation
            Project selected = UIUtils.getDropdownValue(projectComboBox);
            if (selected == null) {
                UIUtils.showWarning("Validation", "Please select a project.");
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
            stopTimerAndSave();
        }
    }

    private void stopTimerAndSave() {
        if (!isTracking) return;

        isTracking = false;
        if (uiTimer != null) {
            uiTimer.stop();
            uiTimer = null;
        }

        if (startTime != null) {
            // Minimum 0.01 hours to prevent zero-logging.
            long seconds = ChronoUnit.SECONDS.between(startTime, LocalDateTime.now());
            double hoursWorked = Math.max(seconds / 3600.0, 0.01);
            saveTimeEntry(hoursWorked);
            startTime = null;
        }

        startStopBtn.setText("Start Timer");
        startStopBtn.getStyleClass().remove("btn-danger");
        if (!startStopBtn.getStyleClass().contains("accent")) {
            startStopBtn.getStyleClass().add("accent");
        }
        projectComboBox.setDisable(false);
        taskDescField.setDisable(false);
        taskDescField.clear();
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
        Project selectedProject = UIUtils.getDropdownValue(projectComboBox);
        if (selectedProject == null) {
            showError("Could not save time entry",
                "The timer's project is no longer available. Re-select a project and start the timer again.");
            return;
        }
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
        UIUtils.showError(title, message);
    }
}
