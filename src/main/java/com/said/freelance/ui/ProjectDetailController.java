package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Project;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public class ProjectDetailController {

    // --- UI Components ---
    @FXML private ListView<Project> projectListView;
    @FXML private TextField projectNameField;
    @FXML private ComboBox<Client> clientComboBox;
    @FXML private ComboBox<String> statusComboBox;
    @FXML private TextArea descriptionArea;

    // --- Data Models ---
    private ObservableList<Project> projectList = FXCollections.observableArrayList();
    private ObservableList<Client> clientList = FXCollections.observableArrayList();
    private Project currentProject;

    @FXML
    public void initialize() {
        // 1. Initialize Combo Boxes
        statusComboBox.setItems(FXCollections.observableArrayList("Draft", "Active", "Completed", "On Hold", "Cancelled"));
        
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
                Project p = new Project(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getInt("client_id"),
                    rs.getString("status"),
                    rs.getString("description")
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
            clientComboBox.setItems(clientList);
            
        } catch (SQLException e) {
            showError("Could not load clients", e.getMessage());
        }
    }

    private void populateForm(Project project) {
        this.currentProject = project;
        projectNameField.setText(project.getName());
        statusComboBox.setValue(project.getStatus());
        descriptionArea.setText(project.getDescription());

        // client_id of 0 means the FK resolved to SQL NULL (ON DELETE SET NULL
        // fired because the original client was deleted) - there's nothing to select.
        if (project.getClientId() <= 0) {
            clientComboBox.getSelectionModel().clearSelection();
            return;
        }

        // Select the correct client in the ComboBox
        boolean found = false;
        for (Client c : clientComboBox.getItems()) {
            if (c.getId() == project.getClientId()) {
                clientComboBox.getSelectionModel().select(c);
                found = true;
                break;
            }
        }
        if (!found) {
            // Defensive: client_id points at a client no longer in the loaded list.
            clientComboBox.getSelectionModel().clearSelection();
        }
    }

    @FXML
    private void handleNewProject(ActionEvent event) {
        currentProject = null;
        projectListView.getSelectionModel().clearSelection();
        projectNameField.clear();
        statusComboBox.getSelectionModel().clearSelection();
        clientComboBox.getSelectionModel().clearSelection();
        descriptionArea.clear();
        projectNameField.requestFocus();
    }

    @FXML
    private void handleSave(ActionEvent event) {
        String name = projectNameField.getText();
        String status = statusComboBox.getValue();
        String desc = descriptionArea.getText();
        Client selectedClient = clientComboBox.getValue();

        if (name == null || name.isEmpty() || selectedClient == null) {
            showError("Validation Error", "Project name and client are required.");
            return;
        }

        if (currentProject == null) {
            // INSERT new project
            String query = "INSERT INTO projects (name, client_id, status, description) VALUES (?, ?, ?, ?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {
                
                pstmt.setString(1, name);
                pstmt.setInt(2, selectedClient.getId());
                pstmt.setString(3, status != null ? status : "Draft");
                pstmt.setString(4, desc);
                pstmt.executeUpdate();
                
            } catch (SQLException e) {
                showError("Could not create project", e.getMessage());
                return;
            }
        } else {
            // UPDATE existing project
            String query = "UPDATE projects SET name = ?, client_id = ?, status = ?, description = ? WHERE id = ?";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {
                
                pstmt.setString(1, name);
                pstmt.setInt(2, selectedClient.getId());
                pstmt.setString(3, status);
                pstmt.setString(4, desc);
                pstmt.setInt(5, currentProject.getId());
                pstmt.executeUpdate();
                
            } catch (SQLException e) {
                showError("Could not update project", e.getMessage());
                return;
            }
        }
        
        // Refresh the list
        loadProjects();
    }

    @FXML
    private void handleDelete(ActionEvent event) {
        if (currentProject == null) return;

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
            "Delete project \"" + currentProject.getName() + "\"?", ButtonType.YES, ButtonType.NO);
        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.YES) return;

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
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}