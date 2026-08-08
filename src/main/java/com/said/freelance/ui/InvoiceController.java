package com.said.freelance.ui;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Invoice;
import com.said.freelance.util.UIUtils;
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
    @FXML private TableColumn<Invoice, Integer> invoiceIdColumn;
    @FXML private TableColumn<Invoice, String> clientColumn, statusColumn;
    @FXML private TableColumn<Invoice, Double> amountColumn;
    @FXML private ComboBox<String> invoiceClientField;
    @FXML private TextField amountField, statusField;

    @FXML public void initialize() {
        invoiceIdColumn.setCellValueFactory(new PropertyValueFactory<>("id"));
        clientColumn.setCellValueFactory(new PropertyValueFactory<>("clientName"));
        amountColumn.setCellValueFactory(new PropertyValueFactory<>("amount"));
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
        invoiceClientField.setItems(names);
    }

    private void loadData() {
        ObservableList<Invoice> invoices = FXCollections.observableArrayList();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM invoices ORDER BY id DESC")) {
            while (rs.next()) {
                invoices.add(new Invoice(
                        rs.getInt("id"),
                        rs.getString("client_name"),
                        rs.getDouble("amount"),
                        rs.getString("status")));
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("load invoices", e);
        }
        invoiceTable.setItems(invoices);
    }

    @FXML private void handleCalculateAmount() {
        String clientName = invoiceClientField.getValue();
        if (clientName == null || clientName.isBlank()) {
            UIUtils.showError("Missing Input", "Select a client first.");
            return;
        }
        String query = "SELECT c.hourly_rate, COALESCE(SUM(t.hours), 0) AS total_hours " +
                "FROM clients c " +
                "JOIN projects p ON c.name = p.client_name " +
                "JOIN time_entries t ON p.project_name = t.project " +
                "WHERE c.name = ? AND (t.billed = 0 OR t.billed IS NULL)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setString(1, clientName);
            ResultSet rs = pstmt.executeQuery();
            if (rs.next()) {
                double rate = rs.getDouble("hourly_rate");
                double hours = rs.getDouble("total_hours");
                if (hours == 0) {
                    UIUtils.showError("No Billable Hours",
                            "This client has no unbilled time entries linked to their projects.");
                    amountField.clear();
                    return;
                }
                amountField.setText(String.format("%.2f", rate * hours));
            } else {
                UIUtils.showError("Client Not Found", "Could not find billing data for this client.");
            }
        } catch (Exception e) {
            UIUtils.showDatabaseError("calculate invoice amount", e);
        }
    }

    @FXML private void handleCreateInvoice() {
        String clientName = invoiceClientField.getValue();
        if (clientName == null || clientName.isBlank() || amountField.getText().isBlank()) {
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
                        "INSERT INTO invoices (client_name, amount, status) VALUES (?, ?, ?)")) {
                    insert.setString(1, clientName);
                    insert.setDouble(2, amount);
                    insert.setString(3, status);
                    insert.executeUpdate();
                }
                try (PreparedStatement markBilled = conn.prepareStatement(
                        "UPDATE time_entries SET billed = 1 " +
                        "WHERE (billed = 0 OR billed IS NULL) AND project IN " +
                        "(SELECT project_name FROM projects WHERE client_name = ?)")) {
                    markBilled.setString(1, clientName);
                    markBilled.executeUpdate();
                }
                conn.commit();
            }

            invoiceClientField.getSelectionModel().clearSelection();
            amountField.clear();
            statusField.clear();
            loadData();
        } catch (NumberFormatException ignored) {
        } catch (Exception e) {
            UIUtils.showDatabaseError("create invoice", e);
        }
    }

    @FXML private void handleDeleteInvoice() {
        Invoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            UIUtils.showError("Delete Failed", "Select an invoice from the table first.");
            return;
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement delete = conn.prepareStatement("DELETE FROM invoices WHERE id = ?")) {
            delete.setInt(1, selected.getId());
            delete.executeUpdate();
            loadData();
        } catch (Exception e) {
            UIUtils.showDatabaseError("delete invoice", e);
        }
    }

    @FXML private void handleExportPDF() {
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
                contentStream.showText("Billed To: " + selected.getClientName());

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

            Alert success = new Alert(Alert.AlertType.INFORMATION);
            success.setTitle("Export Complete");
            success.setHeaderText(null);
            success.setContentText("Invoice successfully exported to Desktop.");
            success.show();

        } catch (Exception e) {
            UIUtils.showError("Export Error", "Failed to generate PDF: " + e.getMessage());
        }
    }
}
