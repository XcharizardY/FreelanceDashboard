package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Project;
import com.said.freelance.util.UIUtils;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import java.sql.*;

public class ProjectDetailController {
    @FXML private TableView<Project> projectTable;
    @FXML private TableColumn<Project, String> projectNameColumn, clientNameColumn, statusColumn;
    @FXML private TableColumn<Project, Double> budgetColumn;
    @FXML private TextField projectNameField, budgetField;
    @FXML private ComboBox<String> clientField;

    @FXML public void initialize() {
        projectNameColumn.setCellValueFactory(new PropertyValueFactory<>("projectName"));
        clientNameColumn.setCellValueFactory(new PropertyValueFactory<>("clientName"));
        budgetColumn.setCellValueFactory(new PropertyValueFactory<>("budget"));
        statusColumn.setCellValueFactory(new PropertyValueFactory<>("status"));
        loadClientNames();
        loadData();
    }

    private void loadClientNames() {
        ObservableList<String> names = FXCollections.observableArrayList();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery("SELECT name FROM clients ORDER BY name")) {
            while (rs.next()) {
                names.add(rs.getString("name"));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("load client list", e);
        }
        clientField.setItems(names);
    }

    private void loadData() {
        ObservableList<Project> projects = FXCollections.observableArrayList();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM projects ORDER BY project_name")) {
            while (rs.next()) {
                projects.add(new Project(
                        rs.getInt("id"),
                        rs.getString("project_name"),
                        rs.getString("client_name"),
                        rs.getDouble("budget"),
                        rs.getString("status")));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("load projects", e);
        }
        projectTable.setItems(projects);
    }

    @FXML private void handleAddProject() {
        if (projectNameField.getText().isBlank()) {
            UIUtils.showError("Missing Input", "Project name is required.");
            return;
        }
        String clientName = clientField.getValue();
        if (clientName == null || clientName.isBlank()) {
            UIUtils.showError("Missing Input", "Select a client from the list.");
            return;
        }
        try {
            double budget = UIUtils.parseSafeDouble(budgetField.getText(), "Budget");
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(
                         "INSERT INTO projects (project_name, client_name, budget, status) VALUES (?, ?, ?, ?)")) {
                pstmt.setString(1, projectNameField.getText().trim());
                pstmt.setString(2, clientName);
                pstmt.setDouble(3, budget);
                pstmt.setString(4, "Active");
                pstmt.executeUpdate();
                projectNameField.clear();
                clientField.getSelectionModel().clearSelection();
                budgetField.clear();
                loadData();
            }
        } catch (NumberFormatException ignored) {
        } catch (Exception e) {
            UIUtils.showDatabaseError("save project", e);
        }
    }

    @FXML private void handleDeleteProject() {
        Project selected = projectTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Delete Failed", "Select a project from the table first.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement check = conn.prepareStatement(
                     "SELECT COUNT(*) AS total FROM time_entries WHERE project = ?")) {
            check.setString(1, selected.getProjectName());
            ResultSet rs = check.executeQuery();
            if (rs.next() && rs.getInt("total") > 0) {
                UIUtils.showError("Delete Blocked",
                        "This project has logged time entries. Delete those entries first.");
                return;
            }
            try (PreparedStatement delete = conn.prepareStatement("DELETE FROM projects WHERE id = ?")) {
                delete.setInt(1, selected.getId());
                delete.executeUpdate();
                loadClientNames();
                loadData();
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("delete project", e);
        }
    }
}
