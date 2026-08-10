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
            e.printStackTrace();
            // TODO: Add UI alert for database failure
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
            e.printStackTrace();
        }
    }

    private void populateForm(Project project) {
        this.currentProject = project;
        projectNameField.setText(project.getName());
        statusComboBox.setValue(project.getStatus());
        descriptionArea.setText(project.getDescription());
        
        // Select the correct client in the ComboBox
        for (Client c : clientComboBox.getItems()) {
            if (c.getId() == project.getClientId()) {
                clientComboBox.getSelectionModel().select(c);
                break;
            }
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
            System.err.println("Validation Error: Name and Client are required.");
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
                e.printStackTrace();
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
                e.printStackTrace();
            }
        }
        
        // Refresh the list
        loadProjects();
    }

    @FXML
    private void handleDelete(ActionEvent event) {
        if (currentProject == null) return;
        
        String query = "DELETE FROM projects WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            
            pstmt.setInt(1, currentProject.getId());
            pstmt.executeUpdate();
            
            handleNewProject(null); // Clear form
            loadProjects(); // Refresh list
            
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
}