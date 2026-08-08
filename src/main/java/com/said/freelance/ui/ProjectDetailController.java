package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Project;
import com.said.freelance.util.UIUtils;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import java.sql.*;

public class ProjectDetailController {
    @FXML private TableView<Project> projectTable;
    @FXML private TableColumn<Project, String> projectNameColumn, statusColumn;
    @FXML private TableColumn<Project, Integer> clientNameColumn;
    @FXML private TableColumn<Project, Double> budgetColumn;
    @FXML private TextField projectNameField, budgetField;
    @FXML private ComboBox<Client> clientField;

    @FXML
    public void initialize() {
        projectNameColumn.setCellValueFactory(new PropertyValueFactory<>("projectName"));
        clientNameColumn.setCellValueFactory(new PropertyValueFactory<>("clientId"));
        budgetColumn.setCellValueFactory(new PropertyValueFactory<>("budget"));
        statusColumn.setCellValueFactory(new PropertyValueFactory<>("status"));
        
        new Thread(this::loadAllFieldsBackground).start();
    }

    private void loadAllFieldsBackground() {
        ObservableList<Client> clients = FXCollections.observableArrayList();
        ObservableList<Project> projects = FXCollections.observableArrayList();

        try (Connection conn = DatabaseConnection.getConnection()) {
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM clients ORDER BY name")) {
                while (rs.next()) {
                    clients.add(new Client(rs.getInt("id"), rs.getString("name"), rs.getString("email"), rs.getString("company"), rs.getDouble("hourly_rate")));
                }
            }
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM projects ORDER BY project_name")) {
                while (rs.next()) {
                    projects.add(new Project(rs.getInt("id"), rs.getString("project_name"), rs.getInt("client_id"), rs.getDouble("budget"), rs.getString("status")));
                }
            }

            Platform.runLater(() -> {
                clientField.setItems(clients);
                projectTable.setItems(projects);
            });
        } catch (Exception e) {
            Platform.runLater(() -> UIUtils.showDatabaseError("sync project data views", e));
        }
    }

    @FXML
    private void handleAddProject() {
        if (projectNameField.getText().isBlank()) {
            UIUtils.showError("Missing Input", "Project name is required.");
            return;
        }
        Client activeClient = clientField.getValue();
        if (activeClient == null) {
            UIUtils.showError("Missing Input", "Select a client target record.");
            return;
        }

        try {
            double budget = UIUtils.parseSafeDouble(budgetField.getText(), "Budget");
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement("INSERT INTO projects (project_name, client_id, budget, status) VALUES (?, ?, ?, ?)")) {
                pstmt.setString(1, projectNameField.getText().trim());
                pstmt.setInt(2, activeClient.getId());
                pstmt.setDouble(3, budget);
                pstmt.setString(4, "Active");
                pstmt.executeUpdate();
                
                projectNameField.clear();
                budgetField.clear();
                clientField.getSelectionModel().clearSelection();
                new Thread(this::loadAllFieldsBackground).start();
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("append project logging entries", e);
        }
    }

    @FXML
    private void handleDeleteProject() {
        Project selected = projectTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Selection missing", "Please specify target model execution path.");
            return;
        }

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement delete = conn.prepareStatement("DELETE FROM projects WHERE id = ?")) {
            delete.setInt(1, selected.getId());
            delete.executeUpdate();
            new Thread(this::loadAllFieldsBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("clean database rows safely", e);
        }
    }
}