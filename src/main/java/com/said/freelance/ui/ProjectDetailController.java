package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Project;
import com.said.freelance.service.ProjectStatusReportService;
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
        com.said.freelance.util.UIUtils.populateDropdown(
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
    }

    private void loadProjects() {
        projectList.clear();
        String query = "SELECT * FROM projects";
        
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
            
        } catch (SQLException e) {
            showError("Could not load projects", e.getMessage());
        }
    }

    private void loadClients() {
        clientList.clear();
        String query = "SELECT * FROM clients";
        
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
            com.said.freelance.util.UIUtils.populateDropdown(clientComboBox, clientList, Client::getName, null, c -> {});
            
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
            com.said.freelance.util.UIUtils.clearDropdown(clientComboBox);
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
            com.said.freelance.util.UIUtils.clearDropdown(clientComboBox);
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
        com.said.freelance.util.UIUtils.clearDropdown(statusComboBox);
        com.said.freelance.util.UIUtils.clearDropdown(clientComboBox);
        estimatedHoursField.clear();
        hoursProgressLabel.setText("");
        descriptionArea.clear();
        projectNameField.requestFocus();
    }

    @FXML
    private void handleSave(ActionEvent event) {
        String name = projectNameField.getText();
        String status = com.said.freelance.util.UIUtils.<String>getDropdownValue(statusComboBox);
        String desc = descriptionArea.getText();
        Client selectedClient = com.said.freelance.util.UIUtils.getDropdownValue(clientComboBox);

        if (name == null || name.isEmpty() || selectedClient == null) {
            showError("Validation Error", "Project name and client are required.");
            return;
        }

        Double estimatedHours = parseEstimatedHours(estimatedHoursField.getText());
        if (estimatedHoursField.getText() != null && !estimatedHoursField.getText().isBlank() && estimatedHours == null) {
            showError("Validation Error", "Estimated hours must be a number.");
            return;
        }
        if (estimatedHours != null && estimatedHours < 0) {
            showError("Validation Error", "Estimated hours cannot be negative.");
            return;
        }

        if (currentProject == null) {
            // INSERT new project
            String query = "INSERT INTO projects (name, client_id, status, description, estimated_hours) VALUES (?, ?, ?, ?, ?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {
                
                pstmt.setString(1, name);
                pstmt.setInt(2, selectedClient.getId());
                pstmt.setString(3, status != null ? status : "Draft");
                pstmt.setString(4, desc);
                if (estimatedHours != null) pstmt.setDouble(5, estimatedHours); else pstmt.setNull(5, java.sql.Types.REAL);
                pstmt.executeUpdate();
                
            } catch (SQLException e) {
                showError("Could not create project", e.getMessage());
                return;
            }
        } else {
            // UPDATE existing project
            String query = "UPDATE projects SET name = ?, client_id = ?, status = ?, description = ?, estimated_hours = ? WHERE id = ?";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {
                
                pstmt.setString(1, name);
                pstmt.setInt(2, selectedClient.getId());
                pstmt.setString(3, status);
                pstmt.setString(4, desc);
                if (estimatedHours != null) pstmt.setDouble(5, estimatedHours); else pstmt.setNull(5, java.sql.Types.REAL);
                pstmt.setInt(6, currentProject.getId());
                pstmt.executeUpdate();
                
            } catch (SQLException e) {
                showError("Could not update project", e.getMessage());
                return;
            }
        }
        
        // Refresh the list
        loadProjects();
    }

    private Double parseEstimatedHours(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return Double.parseDouble(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Builds a current Markdown update and places it directly on the Windows clipboard. */
    @FXML
    private void handleCopyStatusReport(ActionEvent event) {
        if (currentProject == null) {
            com.said.freelance.util.UIUtils.showWarning("Select a project", "Choose a saved project before copying its status report.");
            return;
        }
        try {
            String report = statusReportService.build(currentProject);
            ClipboardContent clipboardContent = new ClipboardContent();
            clipboardContent.putString(report);
            Clipboard.getSystemClipboard().setContent(clipboardContent);
            com.said.freelance.util.UIUtils.showInfo("Status report copied", "Markdown for " + currentProject.getName() + " is ready to paste into email or Slack.");
        } catch (SQLException e) {
            showError("Could not build status report", e.getMessage());
        }
    }

    @FXML
    private void handleDelete(ActionEvent event) {
        if (currentProject == null) return;

        boolean confirmed = com.said.freelance.util.UIUtils.showConfirmation(
            "Confirm Delete", "Delete project \"" + currentProject.getName() + "\"?");
        if (!confirmed) return;

        String query = "DELETE FROM projects WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {

            pstmt.setInt(1, currentProject.getId());
            pstmt.executeUpdate();

            handleNewProject(null);
            loadProjects();

        } catch (SQLException e) {
            showError("Could not delete project", e.getMessage());
        }
    }

    private void showError(String title, String message) {
        com.said.freelance.util.UIUtils.showError(title, message);
    }
}
