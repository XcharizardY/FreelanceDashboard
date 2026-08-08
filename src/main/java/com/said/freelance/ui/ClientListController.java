package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.util.UIUtils;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import java.sql.*;

public class ClientListController {
    @FXML private TableView<Client> clientTable;
    @FXML private TableColumn<Client, String> nameColumn, emailColumn, companyColumn;
    @FXML private TableColumn<Client, Double> rateColumn;
    @FXML private TextField nameField, emailField, companyField, rateField;

    @FXML public void initialize() {
        nameColumn.setCellValueFactory(new PropertyValueFactory<>("name"));
        emailColumn.setCellValueFactory(new PropertyValueFactory<>("email"));
        companyColumn.setCellValueFactory(new PropertyValueFactory<>("company"));
        rateColumn.setCellValueFactory(new PropertyValueFactory<>("hourlyRate"));
        loadData();
    }

    private void loadData() {
        ObservableList<Client> clients = FXCollections.observableArrayList();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM clients ORDER BY name")) {
            while (rs.next()) {
                clients.add(new Client(
                        rs.getInt("id"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("company"),
                        rs.getDouble("hourly_rate")));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("load clients", e);
        }
        clientTable.setItems(clients);
    }

    @FXML private void handleAddClient() {
        if (nameField.getText().isBlank()) {
            UIUtils.showError("Missing Input", "Client name is required.");
            return;
        }
        try {
            double rate = UIUtils.parseSafeDouble(rateField.getText(), "Hourly Rate");
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(
                         "INSERT INTO clients (name, email, company, hourly_rate) VALUES (?, ?, ?, ?)")) {
                pstmt.setString(1, nameField.getText().trim());
                pstmt.setString(2, emailField.getText().trim());
                pstmt.setString(3, companyField.getText().trim());
                pstmt.setDouble(4, rate);
                pstmt.executeUpdate();
                nameField.clear();
                emailField.clear();
                companyField.clear();
                rateField.clear();
                loadData();
            }
        } catch (NumberFormatException ignored) {
        } catch (Exception e) {
            UIUtils.showDatabaseError("save client", e);
        }
    }

    @FXML private void handleDeleteClient() {
        Client selected = clientTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Delete Failed", "Select a client from the table first.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement check = conn.prepareStatement(
                     "SELECT COUNT(*) AS total FROM projects WHERE client_name = ?")) {
            check.setString(1, selected.getName());
            ResultSet rs = check.executeQuery();
            if (rs.next() && rs.getInt("total") > 0) {
                UIUtils.showError("Delete Blocked",
                        "This client has linked projects. Delete those projects first.");
                return;
            }
            try (PreparedStatement delete = conn.prepareStatement("DELETE FROM clients WHERE id = ?")) {
                delete.setInt(1, selected.getId());
                delete.executeUpdate();
                loadData();
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("delete client", e);
        }
    }
}
