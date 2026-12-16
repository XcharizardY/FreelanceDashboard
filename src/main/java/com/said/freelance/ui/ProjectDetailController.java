package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Project;
import com.said.freelance.service.ProjectStatusReportService;
import com.said.freelance.util.UIUtils;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class ProjectDetailController {

    // --- UI Components ---
    @FXML private ListView<Project> projectListView;
    @FXML private TextField projectNameField;
    @FXML private Button clientComboBox;
    @FXML private Button statusComboBox;
    @FXML private TextField estimatedHoursField;
    @FXML private Label hoursProgressLabel;
    @FXML private TextArea descriptionArea;

    // --- Data Models ---
    private ObservableList<Project> projectList = FXCollections.observableArrayList();
    private ObservableList<Client> clientList = FXCollections.observableArrayList();
    private final ProjectStatusReportService statusReportService = new ProjectStatusReportService();
    private Project currentProject;

    @FXML
    public void initialize() {
        // 1. Initialize dropdowns (MenuButton-based - see UIUtils.populateDropdown
        // for why this isn't a ComboBox)
        UIUtils.populateDropdown(
            statusComboBox,
            java.util.List.of("Draft", "Active", "Completed", "On Hold", "Cancelled"),
            s -> s, null, s -> {}
        );
        
        // 2. Load Data from SQLite
        loadClients();
        loadProjects();

        // 3. Setup Master-Detail Listener
        projectListView.getSelectionModel().selectedItemProperty().addListener((obs, oldSelection, newSelection) -> {
            if (newSelection != null) {
                populateForm(newSelection);
            }
        });

        // 4. Custom List Cell Factory to show Project Names instead of memory addresses
        projectListView.setPlaceholder(new Label("No projects yet — click New to create one."));
        projectListView.setCellFactory(param -> new ListCell<Project>() {
            @Override
            protected void updateItem(Project project, boolean empty) {
                super.updateItem(project, empty);
                if (empty || project == null || project.getName() == null) {
                    setText(null);
                } else {
                    setText(project.getName());
                }
            }
        });

        // Show the first project's details immediately instead of an empty form.
        if (!projectList.isEmpty()) {
            projectListView.getSelectionModel().selectFirst();
        }
    }

    private void loadProjects() {
        loadProjects(null);
    }

    /** Reloads the list and, when given, re-selects the project that was just saved. */
    private void loadProjects(Integer selectId) {
        projectList.clear();
        String query = "SELECT * FROM projects ORDER BY name COLLATE NOCASE";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {

            while (rs.next()) {
                Double estHours = rs.getObject("estimated_hours") != null ? rs.getDouble("estimated_hours") : null;
                Project p = new Project(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getInt("client_id"),
                    rs.getString("status"),
                    rs.getString("description"),
                    estHours
                );
                projectList.add(p);
            }
            projectListView.setItems(projectList);

            if (selectId != null) {
                for (Project project : projectList) {
                    if (project.getId() == selectId) {
                        projectListView.getSelectionModel().select(project);
                        projectListView.scrollTo(project);
                        break;
                    }
                }
            }

        } catch (SQLException e) {
            showError("Could not load projects", e.getMessage());
        }
    }

    private void loadClients() {
        clientList.clear();
        String query = "SELECT * FROM clients ORDER BY name COLLATE NOCASE";
        
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {
            
            while (rs.next()) {
                Client c = new Client(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getString("email"),
                    rs.getString("company")
                );
                clientList.add(c);
            }
            UIUtils.populateDropdown(clientComboBox, clientList, Client::getName, null, c -> {});
            
        } catch (SQLException e) {
            showError("Could not load clients", e.getMessage());
        }
    }

    private void populateForm(Project project) {
        this.currentProject = project;
        projectNameField.setText(project.getName());
        estimatedHoursField.setText(project.getEstimatedHours() != null ? formatHours(project.getEstimatedHours()) : "");
        descriptionArea.setText(project.getDescription());
        updateHoursProgress(project);

        String status = project.getStatus();
        statusComboBox.setText(status != null ? status : "Select...");
        statusComboBox.setUserData(status);

        // client_id of 0 means the FK resolved to SQL NULL (ON DELETE SET NULL
        // fired because the original client was deleted) - there's nothing to select.
        if (project.getClientId() <= 0) {
            UIUtils.clearDropdown(clientComboBox);
            return;
        }

        // Select the correct client in the dropdown
        Client match = null;
        for (Client c : clientList) {
            if (c.getId() == project.getClientId()) {
                match = c;
                break;
            }
        }
        if (match != null) {
            clientComboBox.setText(match.getName());
            clientComboBox.setUserData(match);
        } else {
            // Defensive: client_id points at a client no longer in the loaded list.
            UIUtils.clearDropdown(clientComboBox);
        }
    }

    private String formatHours(double hours) {
        return hours == Math.floor(hours) ? String.valueOf((int) hours) : String.valueOf(hours);
    }

    /**
     * Shows tracked-vs-estimated hours for the selected project, so you can
     * see at a glance whether a project is running over its budget.
     */
    private void updateHoursProgress(Project project) {
        double tracked = getTrackedHoursForProject(project.getId());
        Double estimated = project.getEstimatedHours();

        if (estimated == null || estimated <= 0) {
            hoursProgressLabel.setText(String.format("Tracked: %.1f hrs (no estimate set)", tracked));
            hoursProgressLabel.getStyleClass().remove("hours-over-budget");
            return;
        }

        double pct = (tracked / estimated) * 100.0;
        hoursProgressLabel.setText(String.format("Tracked: %.1f / %.1f hrs (%.0f%%)", tracked, estimated, pct));
        if (tracked > estimated) {
            if (!hoursProgressLabel.getStyleClass().contains("hours-over-budget")) {
                hoursProgressLabel.getStyleClass().add("hours-over-budget");
            }
        } else {
            hoursProgressLabel.getStyleClass().remove("hours-over-budget");
        }
    }

    private double getTrackedHoursForProject(int projectId) {
        String query = "SELECT COALESCE(SUM(duration_hours), 0) FROM time_entries WHERE project_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, projectId);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() ? rs.getDouble(1) : 0;
            }
        } catch (SQLException e) {
            return 0;
        }
    }

    @FXML
    private void handleNewProject(ActionEvent event) {
        currentProject = null;
        projectListView.getSelectionModel().clearSelection();
        projectNameField.clear();
        UIUtils.clearDropdown(statusComboBox);
        UIUtils.clearDropdown(clientComboBox);
        estimatedHoursField.clear();
        hoursProgressLabel.setText("");
        descriptionArea.clear();
        projectNameField.requestFocus();
    }

    @FXML
    private void handleSave(ActionEvent event) {
        String name = projectNameField.getText();
        name = name == null ? "" : name.trim();
        String status = UIUtils.<String>getDropdownValue(statusComboBox);
        String desc = descriptionArea.getText();
        Client selectedClient = UIUtils.getDropdownValue(clientComboBox);

        if (name.isEmpty() || selectedClient == null) {
            showError("Validation Error", "Project name and client are required.");
            return;
        }

        Double estimatedHours = parseEstimatedHours(estimatedHoursField.getText());
        if (estimatedHoursField.getText() != null && !estimatedHoursField.getText().isBlank() && estimatedHours == null) {
            showError("Validation Error", "Estimated hours must be a number.");
            return;
        }
        if (estimatedHours != null && (!Double.isFinite(estimatedHours) || estimatedHours < 0)) {
            showError("Validation Error", "Estimated hours must be a finite, non-negative number.");
            return;
        }

        String effectiveStatus = (status == null || status.isBlank()) ? "Draft" : status;
        int savedId;

        if (currentProject == null) {
            // INSERT new project. Capture the generated id so the list can
            // re-select it - otherwise currentProject stays null and a second
            // Save click would insert a duplicate.
            String query = "INSERT INTO projects (name, client_id, status, description, estimated_hours) VALUES (?, ?, ?, ?, ?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query, java.sql.Statement.RETURN_GENERATED_KEYS)) {

                pstmt.setString(1, name);
                pstmt.setInt(2, selectedClient.getId());
                pstmt.setString(3, effectiveStatus);
                pstmt.setString(4, desc);
                if (estimatedHours != null) pstmt.setDouble(5, estimatedHours); else pstmt.setNull(5, java.sql.Types.REAL);
                pstmt.executeUpdate();

                try (ResultSet keys = pstmt.getGeneratedKeys()) {
                    if (!keys.next()) {
                        showError("Could not create project", "The database did not return the new project id.");
                        return;
                    }
                    savedId = keys.getInt(1);
                }

            } catch (SQLException e) {
                showError("Could not create project", e.getMessage());
                return;
            }
        } else {
            // UPDATE existing project
            savedId = currentProject.getId();
            String query = "UPDATE projects SET name = ?, client_id = ?, status = ?, description = ?, estimated_hours = ? WHERE id = ?";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {

                pstmt.setString(1, name);
                pstmt.setInt(2, selectedClient.getId());
                pstmt.setString(3, effectiveStatus);
                pstmt.setString(4, desc);
                if (estimatedHours != null) pstmt.setDouble(5, estimatedHours); else pstmt.setNull(5, java.sql.Types.REAL);
                pstmt.setInt(6, savedId);
                if (pstmt.executeUpdate() == 0) {
                    showError("Could not update project", "It may have been deleted. Refresh the list and try again.");
                    return;
                }

            } catch (SQLException e) {
                showError("Could not update project", e.getMessage());
                return;
            }
        }

        // Refresh the list and keep the saved project selected.
        loadProjects(savedId);
    }

    private Double parseEstimatedHours(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            double value = Double.parseDouble(text.trim());
            return Double.isFinite(value) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Builds a current Markdown update and places it directly on the Windows clipboard. */
    @FXML
    private void handleCopyStatusReport(ActionEvent event) {
        if (currentProject == null) {
            UIUtils.showWarning("Select a project", "Choose a saved project before copying its status report.");
            return;
        }
        try {
            String report = statusReportService.build(currentProject);
            ClipboardContent clipboardContent = new ClipboardContent();
            clipboardContent.putString(report);
            Clipboard.getSystemClipboard().setContent(clipboardContent);
            UIUtils.showInfo("Status report copied", "Markdown for " + currentProject.getName() + " is ready to paste into email or Slack.");
        } catch (SQLException e) {
            showError("Could not build status report", e.getMessage());
        }
    }

    @FXML
    private void handleDelete(ActionEvent event) {
        if (currentProject == null) return;

        int billedEntries = getBilledEntryCountForProject(currentProject.getId());
        if (billedEntries < 0) {
            showError("Could not check project billing", "Try again before deleting this project.");
            return;
        }
        if (billedEntries > 0) {
            UIUtils.showWarning("Project has billed time",
                "Project \"" + currentProject.getName() + "\" has " + billedEntries +
                " time entr" + (billedEntries == 1 ? "y" : "ies") + " that were already billed.\n\n" +
                "Deleting it would erase time history attached to invoices. Mark the project " +
                "Completed or Cancelled instead, or delete the draft invoices that reference it first.");
            return;
        }

        double trackedHours = getTrackedHoursForProject(currentProject.getId());
        String message = "Delete project \"" + currentProject.getName() + "\"?";
        if (trackedHours > 0) {
            // time_entries has ON DELETE CASCADE, so this is real data loss.
            message += String.format(" Its %.1f unbilled tracked hours will also be deleted.", trackedHours);
        }

        boolean confirmed = UIUtils.showConfirmation("Confirm Delete", message);
        if (!confirmed) return;

        String query = "DELETE FROM projects WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {

            pstmt.setInt(1, currentProject.getId());
            pstmt.executeUpdate();

            handleNewProject(null);
            loadProjects();

        } catch (SQLException e) {
            showError("Could not delete project", "The project could not be deleted. Please try again.");
        }
    }

    /** Returns -1 when the check itself fails, so callers can refuse the delete. */
    private int getBilledEntryCountForProject(int projectId) {
        String query = "SELECT COUNT(*) FROM time_entries WHERE project_id = ? " +
                       "AND (invoice_id IS NOT NULL OR billed_at IS NOT NULL)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, projectId);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            return -1;
        }
    }

    private void showError(String title, String message) {
        UIUtils.showError(title, message);
    }
}
