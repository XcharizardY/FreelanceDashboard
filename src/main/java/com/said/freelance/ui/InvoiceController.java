package com.said.freelance.ui;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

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

import java.awt.Color;
import java.io.File;
import java.sql.*;
import java.time.LocalDate;

public class InvoiceController {
    @FXML private TableView<Invoice> invoiceTable;
    @FXML private TableColumn<Invoice, Integer> invoiceIdColumn, clientColumn;
    @FXML private TableColumn<Invoice, String> statusColumn;
    @FXML private TableColumn<Invoice, Double> amountColumn;
    @FXML private ComboBox<Client> invoiceClientField;
    @FXML private TextField amountField, statusField;

    @FXML 
    public void initialize() {
        invoiceIdColumn.setCellValueFactory(new PropertyValueFactory<>("id"));
        clientColumn.setCellValueFactory(new PropertyValueFactory<>("clientId"));
        amountColumn.setCellValueFactory(new PropertyValueFactory<>("amount"));
        statusColumn.setCellValueFactory(new PropertyValueFactory<>("status"));
        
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
                        rs.getInt("id"),
                        rs.getInt("client_id"),
                        rs.getDouble("amount"),
                        rs.getString("status"),
                        rs.getString("date_created")
                    ));
                }
            }

            Platform.runLater(() -> {
                invoiceClientField.setItems(clients);
                invoiceTable.setItems(invoices);
            });
        } catch (Exception e) {
            Platform.runLater(() -> UIUtils.showDatabaseError("load invoices engine", e));
        }
    }

    @FXML 
    private void handleCalculateAmount() {
        Client selectedClient = invoiceClientField.getValue();
        if (selectedClient == null) {
            UIUtils.showError("Missing Input", "Select a client first.");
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
                    UIUtils.showError("No Billable Hours", "This client has no unbilled time entries linked to their projects.");
                    amountField.clear();
                    return;
                }
                amountField.setText(String.format("%.2f", rate * hours));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("calculate invoice amount", e);
        }
    }

    @FXML 
    private void handleCreateInvoice() {
        Client selectedClient = invoiceClientField.getValue();
        if (selectedClient == null || amountField.getText().isBlank()) {
            UIUtils.showError("Missing Input", "Select a client and enter an amount.");
            return;
        }
        try {
            double amount = UIUtils.parseSafeDouble(amountField.getText(), "Amount");
            if (amount <= 0) {
                UIUtils.showError("Invalid Input", "Amount must be greater than zero.");
                return;
            }
            String status = statusField.getText().isBlank() ? "Pending" : statusField.getText().trim();

            try (Connection conn = DatabaseConnection.getConnection()) {
                conn.setAutoCommit(false);
                try (PreparedStatement insert = conn.prepareStatement(
                    "INSERT INTO invoices (client_id, amount, status, date_created) VALUES (?, ?, ?, ?)")) {
                    insert.setInt(1, selectedClient.getId());
                    insert.setDouble(2, amount);
                    insert.setString(3, status);
                    insert.setString(4, LocalDate.now().toString());
                    insert.executeUpdate();
                }
                try (PreparedStatement markBilled = conn.prepareStatement(
                    "UPDATE time_entries SET billed = 1 WHERE (billed = 0 OR billed IS NULL) AND project_id IN " +
                    "(SELECT id FROM projects WHERE client_id = ?)")) {
                    markBilled.setInt(1, selectedClient.getId());
                    markBilled.executeUpdate();
                }
                conn.commit();
            }

            amountField.clear();
            statusField.clear();
            invoiceClientField.getSelectionModel().clearSelection();
            new Thread(this::loadInvoiceViewDataBackground).start();
        } catch (NumberFormatException ignored) {
        } catch (Exception e) {
            UIUtils.showDatabaseError("create invoice", e);
        }
    }

    @FXML 
    private void handleDeleteInvoice() {
        Invoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Delete Failed", "Select an invoice from the table first.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement delete = conn.prepareStatement("DELETE FROM invoices WHERE id = ?")) {
            delete.setInt(1, selected.getId());
            delete.executeUpdate();
            new Thread(this::loadInvoiceViewDataBackground).start();
        } catch (Exception e) {
            UIUtils.showDatabaseError("delete invoice", e);
        }
    }

    @FXML 
    private void handleExportPDF() {
        Invoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Export Failed", "Please select an invoice from the table first.");
            return;
        }

        String desktopPath = System.getProperty("user.home") + "/Desktop/Invoice_" + selected.getId() + ".pdf";

        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);

            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.beginText();
                contentStream.setFont(PDType1Font.HELVETICA_BOLD, 24);
                contentStream.setNonStrokingColor(new Color(127, 0, 2));
                contentStream.newLineAtOffset(50, 700);
                contentStream.showText("FREELANCE INVOICE");

                contentStream.setFont(PDType1Font.HELVETICA, 12);
                contentStream.setNonStrokingColor(new Color(50, 50, 50));
                contentStream.newLineAtOffset(0, -30);
                contentStream.showText("Date: " + LocalDate.now().toString());
                contentStream.newLineAtOffset(0, -20);
                contentStream.showText("Invoice ID: #" + selected.getId());

                contentStream.setFont(PDType1Font.HELVETICA_BOLD, 14);
                contentStream.setNonStrokingColor(Color.BLACK);
                contentStream.newLineAtOffset(0, -40);
                contentStream.showText("Billed To Client ID: " + selected.getClientId());

                contentStream.setFont(PDType1Font.HELVETICA_BOLD, 18);
                contentStream.setNonStrokingColor(new Color(127, 0, 2));
                contentStream.newLineAtOffset(0, -60);
                contentStream.showText("Total Amount Due: $" + String.format("%.2f", selected.getAmount()));

                contentStream.setFont(PDType1Font.HELVETICA, 12);
                contentStream.setNonStrokingColor(new Color(50, 50, 50));
                contentStream.newLineAtOffset(0, -25);
                contentStream.showText("Status: " + selected.getStatus());
                contentStream.endText();
            }

            document.save(new File(desktopPath));
            Platform.runLater(() -> {
                Alert success = new Alert(Alert.AlertType.INFORMATION);
                success.setTitle("Export Complete");
                success.setHeaderText(null);
                success.setContentText("Invoice successfully exported to Desktop.");
                success.show();
            });
        } catch (Exception e) {
            UIUtils.showError("Export Error", "Failed to generate PDF: " + e.getMessage());
        }
    }
}