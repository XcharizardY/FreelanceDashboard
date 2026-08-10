package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.util.UIUtils;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.util.converter.DoubleStringConverter;
import java.sql.*;

public class ClientListController {
    @FXML private TableView<Client> clientTable;
    @FXML private TableColumn<Client, String> nameColumn, emailColumn, companyColumn;
    @FXML private TableColumn<Client, Double> rateColumn;
    @FXML private TextField nameField, emailField, companyField, rateField;
    
    // Search control field
    @FXML private TextField searchField;
    private ObservableList<Client> masterDataList = FXCollections.observableArrayList();

    @FXML 
    public void initialize() {
        clientTable.setEditable(true);

        nameColumn.setCellValueFactory(new PropertyValueFactory<>("name"));
        nameColumn.setCellFactory(TextFieldTableCell.forTableColumn());
        nameColumn.setOnEditCommit(event -> updateField("name", event.getNewValue(), event.getRowValue().getId()));

        emailColumn.setCellValueFactory(new PropertyValueFactory<>("email"));
        emailColumn.setCellFactory(TextFieldTableCell.forTableColumn());
        emailColumn.setOnEditCommit(event -> updateField("email", event.getNewValue(), event.getRowValue().getId()));

        companyColumn.setCellValueFactory(new PropertyValueFactory<>("company"));
        companyColumn.setCellFactory(TextFieldTableCell.forTableColumn());
        companyColumn.setOnEditCommit(event -> updateField("company", event.getNewValue(), event.getRowValue().getId()));

        rateColumn.setCellValueFactory(new PropertyValueFactory<>("hourlyRate"));
        rateColumn.setCellFactory(TextFieldTableCell.forTableColumn(new DoubleStringConverter()));
        rateColumn.setOnEditCommit(event -> updateRateField(event.getNewValue(), event.getRowValue().getId()));

        setupFilteringEngine();
        loadData();
    }

    private void setupFilteringEngine() {
        FilteredList<Client> filteredData = new FilteredList<>(masterDataList, p -> true);

        searchField.textProperty().addListener((observable, oldValue, newValue) -> {
            filteredData.setPredicate(client -> {
                if (newValue == null || newValue.isBlank()) {
                    return true;
                }
                String lowerCaseFilter = newValue.toLowerCase().trim();

                if (client.getName().toLowerCase().contains(lowerCaseFilter)) {
                    return true; 
                } else if (client.getEmail() != null && client.getEmail().toLowerCase().contains(lowerCaseFilter)) {
                    return true;
                } else if (client.getCompany() != null && client.getCompany().toLowerCase().contains(lowerCaseFilter)) {
                    return true;
                }
                return false; 
            });
        });

        SortedList<Client> sortedData = new SortedList<>(filteredData);
        sortedData.comparatorProperty().bind(clientTable.comparatorProperty());
        clientTable.setItems(sortedData);
    }

    private void loadData() {
        masterDataList.clear();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM clients ORDER BY name")) {
            while (rs.next()) {
                masterDataList.add(new Client(rs.getInt("id"), rs.getString("name"), rs.getString("email"), rs.getString("company"), rs.getDouble("hourly_rate")));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("load clients", e);
        }
    }

    private void updateField(String columnName, String newValue, int id) {
        String query = "UPDATE clients SET " + columnName + " = ? WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setString(1, newValue.trim());
            pstmt.setInt(2, id);
            pstmt.executeUpdate();
            loadData();
        } catch (Exception e) {
            UIUtils.showDatabaseError("update client inline field", e);
        }
    }

    private void updateRateField(Double newValue, int id) {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement("UPDATE clients SET hourly_rate = ? WHERE id = ?")) {
            pstmt.setDouble(1, newValue);
            pstmt.setInt(2, id);
            pstmt.executeUpdate();
            loadData();
        } catch (Exception e) {
            UIUtils.showDatabaseError("update client rate", e);
        }
    }

    @FXML
    private void handleManualBackupTrigger() {
        try {
            java.nio.file.Path source = java.nio.file.Paths.get(DatabaseConnection.getDatabasePath());
            if (java.nio.file.Files.exists(source)) {
                java.io.File backupDir = new java.io.File(System.getProperty("user.home"), "Freelance_Backups");
                if (!backupDir.exists()) {
                    backupDir.mkdirs();
                }

                String timestamp = java.time.LocalDateTime.now().format(
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                java.nio.file.Path dest = java.nio.file.Paths.get(
                    backupDir.getAbsolutePath(), "freelance_manual_backup_" + timestamp + ".db");

                java.nio.file.Files.copy(source, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                
                Alert success = new Alert(Alert.AlertType.INFORMATION);
                success.setTitle("Backup Successful");
                success.setHeaderText("Database Saved Securely");
                success.setContentText("Snapshot stored at:\n" + dest.toAbsolutePath());
                success.showAndWait();
            }
        } catch (Exception e) {
            UIUtils.showError("Backup Failed", "Could not safely export database state: " + e.getMessage());
        }
    }

    @FXML 
    private void handleAddClient() {
        if (nameField.getText().isBlank()) {
            UIUtils.showError("Missing Input", "Client name is required.");
            return;
        }
        try {
            double rate = UIUtils.parseSafeDouble(rateField.getText(), "Hourly Rate");
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement("INSERT INTO clients (name, email, company, hourly_rate) VALUES (?, ?, ?, ?)")) {
                pstmt.setString(1, nameField.getText().trim());
                pstmt.setString(2, emailField.getText().trim());
                pstmt.setString(3, companyField.getText().trim());
                pstmt.setDouble(4, rate);
                pstmt.executeUpdate();
                nameField.clear(); emailField.clear(); companyField.clear(); rateField.clear();
                loadData();
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("save client", e);
        }
    }

   @FXML 
    private void handleDeleteClient() {
        Client selected = clientTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Delete Failed", "Select a client from the table first.");
            return;
        }

        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.setTitle("Confirm Client Deletion");
        confirmation.setHeaderText("Are you sure you want to delete: " + selected.getName() + "?");
        confirmation.setContentText("This will prevent tracking new entries against this profile. This action cannot be undone.");

        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return; // Halt operation safely
        }

        try (Connection conn = DatabaseConnection.getConnection();
            PreparedStatement check = conn.prepareStatement("SELECT COUNT(*) AS total FROM projects WHERE client_id = ?")) {
            check.setInt(1, selected.getId());
            ResultSet rs = check.executeQuery();
            if (rs.next() && rs.getInt("total") > 0) {
                UIUtils.showError("Delete Blocked", "This client has linked projects. Please remove those first.");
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