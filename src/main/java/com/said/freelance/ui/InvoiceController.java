package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Invoice;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class InvoiceController {

    // --- UI Components ---
    @FXML private TableView<Invoice> invoiceTable;
    @FXML private TableColumn<Invoice, String> invoiceIdCol;
    @FXML private TableColumn<Invoice, String> clientCol;
    @FXML private TableColumn<Invoice, String> amountCol;
    @FXML private TableColumn<Invoice, String> dateCol;
    @FXML private TableColumn<Invoice, String> statusCol;

    // --- Data Model ---
    private ObservableList<Invoice> invoiceList = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        // 1. Map Table Columns to Invoice Model properties
        invoiceIdCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNumber"));
        clientCol.setCellValueFactory(new PropertyValueFactory<>("clientName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("amountFormatted"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("issueDate"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("status"));

        // 2. Custom CellFactory for the Status Column (Injects your AtlantaFX Semantic CSS)
        statusCol.setCellFactory(column -> new TableCell<Invoice, String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                
                // Clear any recycled CSS classes first to prevent overlaps
                getStyleClass().removeAll(
                    "status-cell-draft", 
                    "status-cell-sent", 
                    "status-cell-paid", 
                    "status-cell-overdue", 
                    "status-cell-cancelled"
                );

                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item);
                    
                    // Apply the correct CSS class based on the database value
                    switch (item.toLowerCase()) {
                        case "draft": getStyleClass().add("status-cell-draft"); break;
                        case "sent": getStyleClass().add("status-cell-sent"); break;
                        case "paid": getStyleClass().add("status-cell-paid"); break;
                        case "overdue": getStyleClass().add("status-cell-overdue"); break;
                        case "cancelled": getStyleClass().add("status-cell-cancelled"); break;
                    }
                }
            }
        });

        // 3. Load Data
        loadInvoices();
    }

    private void loadInvoices() {
        invoiceList.clear();
        
        // JOIN query to grab the client's name alongside the invoice data
        String query = "SELECT i.*, c.name as client_name FROM invoices i " +
                       "LEFT JOIN clients c ON i.client_id = c.id " +
                       "ORDER BY i.issue_date DESC";
        
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {
            
            while (rs.next()) {
                Invoice invoice = new Invoice(
                    rs.getInt("id"),
                    rs.getString("invoice_number"),
                    rs.getInt("client_id"),
                    rs.getDouble("amount"),
                    rs.getString("issue_date"),
                    rs.getString("status")
                );
                
                // Assuming your Invoice model has a setter/getter for the joined client name
                invoice.setClientName(rs.getString("client_name"));
                
                invoiceList.add(invoice);
            }
            invoiceTable.setItems(invoiceList);
            
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    @FXML
    private void handleCreateInvoice(ActionEvent event) {
        // Placeholder for creating a new invoice. 
        // This could open a new dialog window or swap to an 'invoice-editor.fxml' view.
        System.out.println("Triggered: Create New Invoice");
    }
}