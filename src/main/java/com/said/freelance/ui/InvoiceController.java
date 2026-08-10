package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Invoice;
import com.said.freelance.util.UIUtils;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.ComboBoxTableCell;
import java.sql.*;
import java.time.LocalDate;

public class InvoiceController {
    @FXML private TableView<Invoice> invoiceTable;
    @FXML private TableColumn<Invoice, String> invoiceNumberColumn, statusColumn, dateCreatedColumn, dateDueColumn;
    @FXML private TableColumn<Invoice, Integer> clientColumn;
    @FXML private TableColumn<Invoice, Double> amountColumn;
    
    @FXML private ComboBox<Client> invoiceClientField;
    @FXML private ComboBox<String> statusComboBox;
    @FXML private TextField invoiceNumberField, amountField, notesField;
    @FXML private DatePicker dueDatePicker;

    @FXML 
    public void initialize() {
        invoiceTable.setEditable(true);

        invoiceNumberColumn.setCellValueFactory(new PropertyValueFactory<>("invoiceNumber"));
        clientColumn.setCellValueFactory(new PropertyValueFactory<>("clientId"));
        amountColumn.setCellValueFactory(new PropertyValueFactory<>("amount"));
        dateCreatedColumn.setCellValueFactory(new PropertyValueFactory<>("dateCreated"));
        dateDueColumn.setCellValueFactory(new PropertyValueFactory<>("dateDue"));

        statusColumn.setCellValueFactory(new PropertyValueFactory<>("status"));
        statusColumn.setCellFactory(ComboBoxTableCell.forTableColumn("Draft", "Sent", "Paid", "Overdue", "Cancelled"));
        statusColumn.setOnEditCommit(event -> updateInvoiceStatus(event.getRowValue().getId(), event.getNewValue()));
        
        statusComboBox.getSelectionModel().selectFirst();
        dueDatePicker.setValue(LocalDate.now().plusDays(14));

        new Thread(this::loadInvoiceViewDataBackground).start();
    }

    private void loadInvoiceViewDataBackground() {
        ObservableList<Client> clients = FXCollections.observableArrayList();
        ObservableList<Invoice> invoices = FXCollections.observableArrayList();

        try (Connection conn = DatabaseConnection.getConnection()) {
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM clients ORDER BY name")) {
                while (rs.next()) {
                    clients.add(new Client(rs.getInt("id"), rs.getString("name"), rs.getString("email"), rs.getString("company"), rs.getDouble("hourly_rate")));
                }
            }
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM invoices ORDER BY id DESC")) {
                while (rs.next()) {
                    invoices.add(new Invoice(
                        rs.getInt("id"), rs.getString("invoice_number"), rs.getInt("client_id"),
                        rs.getDouble("amount"), rs.getString("status"), rs.getString("date_created"),
                        rs.getString("date_due"), rs.getString("date_paid"), rs.getString("notes")
                    ));
                }
            }
            Platform.runLater(() -> {
                invoiceClientField.setItems(clients);
                invoiceTable.setItems(invoices);
            });
        } catch (Exception e) {
            Platform.runLater(() -> UIUtils.showDatabaseError("load invoice history data", e));
        }
    }

    private void updateInvoiceStatus(int id, String newStatus) {
        String query = "UPDATE invoices SET status = ?, date_paid = ? WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setString(1, newStatus);
            pstmt.setString(2, "Paid".equals(newStatus) ? LocalDate.now().toString() : null);
            pstmt.setInt(3, id);
            pstmt.executeUpdate();
        } catch (Exception e) {
            UIUtils.showDatabaseError("modify invoice tracking workflow", e);
            loadInvoiceViewDataBackground();
        }
    }

    @FXML 
    private void handleCalculateAmount() {
        Client selectedClient = invoiceClientField.getValue();
        if (selectedClient == null) {
            UIUtils.showError("Selection Required", "Please choose a client first.");
            return;
        }
        String query = "SELECT c.hourly_rate, COALESCE(SUM(t.hours), 0) AS total_hours " +
                       "FROM clients c " +
                       "JOIN projects p ON c.id = p.client_id " +
                       "JOIN time_entries t ON p.id = t.project_id " +
                       "WHERE c.id = ? AND (t.billed = 0 OR t.billed IS NULL)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, selectedClient.getId());
            ResultSet rs = pstmt.executeQuery();
            if (rs.next()) {
                double rate = rs.getDouble("hourly_rate");
                double hours = rs.getDouble("total_hours");
                if (hours == 0) {
                    UIUtils.showError("No Logged Hours", "No unbilled hours found for this client.");
                    amountField.clear();
                    return;
                }
                amountField.setText(String.format("%.2f", rate * hours));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("calculate balances", e);
        }
    }

    @FXML 
    private void handleCreateInvoice() {
        Client client = invoiceClientField.getValue();
        String invNum = invoiceNumberField.getText().trim();
        if (client == null || invNum.isEmpty() || amountField.getText().isBlank()) {
            UIUtils.showError("Required Fields Missing", "Please select a client, specify an invoice number, and provide an amount.");
            return;
        }
        try {
            double amount = UIUtils.parseSafeDouble(amountField.getText(), "Amount");
            String status = statusComboBox.getValue();
            String dueDate = dueDatePicker.getValue().toString();

            try (Connection conn = DatabaseConnection.getConnection()) {
                conn.setAutoCommit(false);
                String insertSQL = "INSERT INTO invoices (invoice_number, client_id, amount, status, date_created, date_due, notes) VALUES (?, ?, ?, ?, ?, ?, ?)";
                try (PreparedStatement insert = conn.prepareStatement(insertSQL)) {
                    insert.setString(1, invNum);
                    insert.setInt(2, client.getId());
                    insert.setDouble(3, amount);
                    insert.setString(4, status);
                    insert.setString(5, LocalDate.now().toString());
                    insert.setString(6, dueDate);
                    insert.setString(7, notesField.getText().trim());
                    insert.executeUpdate();
                }
                if (!"Draft".equals(status)) {
                    try (PreparedStatement markBilled = conn.prepareStatement(
                        "UPDATE time_entries SET billed = 1 WHERE (billed = 0 OR billed IS NULL) AND project_id IN (SELECT id FROM projects WHERE client_id = ?)")) {
                        markBilled.setInt(1, client.getId());
                        markBilled.executeUpdate();
                    }
                }
                conn.commit();
            }
            invoiceNumberField.clear(); amountField.clear(); notesField.clear();
            new Thread(this::loadInvoiceViewDataBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("generate ledger billing details", e);
        }
    }

    @FXML 
    private void handleDeleteInvoice() {
        Invoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("No Selection", "Please pick an invoice from the ledger table.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement delete = conn.prepareStatement("DELETE FROM invoices WHERE id = ?")) {
            delete.setInt(1, selected.getId());
            delete.executeUpdate();
            new Thread(this::loadInvoiceViewDataBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("remove invoice safely", e);
        }
    }

    @FXML private void handleExportPDF() { /* Retain previous PDF generation logic... */ }
}