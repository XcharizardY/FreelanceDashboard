package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Invoice;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.util.Callback;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

public class InvoiceController {

    @FXML private TableView<Invoice> invoiceTable;
    @FXML private TableColumn<Invoice, String> invoiceIdCol;
    @FXML private TableColumn<Invoice, String> clientCol;
    @FXML private TableColumn<Invoice, String> amountCol;
    @FXML private TableColumn<Invoice, String> dateCol;
    @FXML private TableColumn<Invoice, String> statusCol;
    @FXML private TableColumn<Invoice, Void> actionsCol;

    private ObservableList<Invoice> invoiceList = FXCollections.observableArrayList();
    private ObservableList<Client> clientList = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        invoiceIdCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNumber"));
        clientCol.setCellValueFactory(new PropertyValueFactory<>("clientName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("amountFormatted"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("issueDate"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("status"));

        statusCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll(
                    "status-cell-draft", "status-cell-sent", "status-cell-paid",
                    "status-cell-overdue", "status-cell-cancelled"
                );
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item);
                    switch (item.toLowerCase()) {
                        case "draft" -> getStyleClass().add("status-cell-draft");
                        case "sent" -> getStyleClass().add("status-cell-sent");
                        case "paid" -> getStyleClass().add("status-cell-paid");
                        case "overdue" -> getStyleClass().add("status-cell-overdue");
                        case "cancelled" -> getStyleClass().add("status-cell-cancelled");
                    }
                }
            }
        });

        setupActionsColumn();
        loadClients();
        loadInvoices();
    }

    private void loadClients() {
        clientList.clear();
        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM clients ORDER BY name")) {
            while (rs.next()) {
                clientList.add(new Client(
                    rs.getInt("id"), rs.getString("name"),
                    rs.getString("email"), rs.getString("company")
                ));
            }
        } catch (SQLException e) {
            showError("Could not load clients", e.getMessage());
        }
    }

    private void loadInvoices() {
        invoiceList.clear();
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
                invoice.setClientName(rs.getString("client_name"));
                invoiceList.add(invoice);
            }
            invoiceTable.setItems(invoiceList);

        } catch (SQLException e) {
            showError("Could not load invoices", e.getMessage());
        }
    }

    private void setupActionsColumn() {
        Callback<TableColumn<Invoice, Void>, TableCell<Invoice, Void>> factory = param -> new TableCell<>() {
            private final Button btnPaid = new Button("Mark Paid");
            private final Button btnDelete = new Button("Delete");
            private final HBox pane = new HBox(8, btnPaid, btnDelete);

            {
                pane.setAlignment(Pos.CENTER);
                setAlignment(Pos.CENTER);
                btnPaid.getStyleClass().add("btn-secondary");
                btnDelete.getStyleClass().add("btn-danger");

                btnPaid.setOnAction(e -> markPaid(getTableView().getItems().get(getIndex())));
                btnDelete.setOnAction(e -> deleteInvoice(getTableView().getItems().get(getIndex())));
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    Invoice invoice = getTableView().getItems().get(getIndex());
                    btnPaid.setDisable("Paid".equalsIgnoreCase(invoice.getStatus()));
                    setGraphic(pane);
                }
            }
        };
        actionsCol.setCellFactory(factory);
    }

    private void markPaid(Invoice invoice) {
        String query = "UPDATE invoices SET status = 'Paid' WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, invoice.getId());
            pstmt.executeUpdate();
            loadInvoices();
        } catch (SQLException e) {
            showError("Could not update invoice", e.getMessage());
        }
    }

    private void deleteInvoice(Invoice invoice) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
            "Delete invoice " + invoice.getInvoiceNumber() + "?", ButtonType.YES, ButtonType.NO);
        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.YES) return;

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement("DELETE FROM invoices WHERE id = ?")) {
            pstmt.setInt(1, invoice.getId());
            pstmt.executeUpdate();
            loadInvoices();
        } catch (SQLException e) {
            showError("Could not delete invoice", e.getMessage());
        }
    }

    @FXML
    private void handleCreateInvoice(ActionEvent event) {
        if (clientList.isEmpty()) {
            showError("No clients", "Add a client before creating an invoice.");
            return;
        }

        Dialog<InvoiceForm> dialog = new Dialog<>();
        dialog.setTitle("Create Invoice");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        ComboBox<Client> clientBox = new ComboBox<>(clientList);
        clientBox.setMaxWidth(Double.MAX_VALUE);
        TextField amountField = new TextField();
        DatePicker datePicker = new DatePicker(LocalDate.now());
        ComboBox<String> statusBox = new ComboBox<>(FXCollections.observableArrayList("Draft", "Sent"));
        statusBox.setValue("Draft");
        Label hoursLabel = new Label("Tracked hours: 0.0");

        clientBox.valueProperty().addListener((obs, old, client) -> {
            if (client != null) {
                hoursLabel.setText("Tracked hours: " + String.format("%.1f", getTrackedHours(client.getId())));
            }
        });
        if (!clientList.isEmpty()) clientBox.getSelectionModel().selectFirst();

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Client *"), 0, 0);
        grid.add(clientBox, 1, 0);
        grid.add(new Label("Amount *"), 0, 1);
        grid.add(amountField, 1, 1);
        grid.add(new Label("Issue Date"), 0, 2);
        grid.add(datePicker, 1, 2);
        grid.add(new Label("Status"), 0, 3);
        grid.add(statusBox, 1, 3);
        grid.add(hoursLabel, 1, 4);
        dialog.getDialogPane().setContent(grid);

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        Runnable validate = () -> {
            boolean valid = clientBox.getValue() != null && parseAmount(amountField.getText()) > 0;
            okButton.setDisable(!valid);
        };
        clientBox.valueProperty().addListener((o, a, b) -> validate.run());
        amountField.textProperty().addListener((o, a, b) -> validate.run());
        validate.run();

        dialog.setResultConverter(button -> {
            if (button != ButtonType.OK) return null;
            Client client = clientBox.getValue();
            double amount = parseAmount(amountField.getText());
            if (client == null || amount <= 0) return null;
            String date = datePicker.getValue() != null
                ? datePicker.getValue().format(DateTimeFormatter.ISO_LOCAL_DATE)
                : LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
            return new InvoiceForm(client.getId(), amount, date, statusBox.getValue());
        });

        Optional<InvoiceForm> result = dialog.showAndWait();
        if (result.isEmpty()) return;

        InvoiceForm form = result.get();
        String invoiceNumber = generateInvoiceNumber();

        String query = "INSERT INTO invoices (invoice_number, client_id, amount, issue_date, status) VALUES (?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query, java.sql.Statement.RETURN_GENERATED_KEYS)) {
            pstmt.setString(1, invoiceNumber);
            pstmt.setInt(2, form.clientId());
            pstmt.setDouble(3, form.amount());
            pstmt.setString(4, form.issueDate());
            pstmt.setString(5, form.status());
            pstmt.executeUpdate();

            int newInvoiceId;
            try (ResultSet keys = pstmt.getGeneratedKeys()) {
                newInvoiceId = keys.next() ? keys.getInt(1) : -1;
            }
            if (newInvoiceId > 0) {
                markHoursAsBilled(form.clientId(), newInvoiceId);
            }

            loadInvoices();
        } catch (SQLException e) {
            showError("Could not create invoice", e.getMessage());
        }
    }

    /**
     * Attaches every currently-unbilled time entry for this client's projects
     * to the newly created invoice, so future invoices won't double-count them.
     */
    private void markHoursAsBilled(int clientId, int invoiceId) {
        String query = "UPDATE time_entries SET invoice_id = ? " +
                       "WHERE invoice_id IS NULL AND project_id IN " +
                       "(SELECT id FROM projects WHERE client_id = ?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, invoiceId);
            pstmt.setInt(2, clientId);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            showError("Invoice created, but could not mark hours as billed", e.getMessage());
        }
    }

    private double getTrackedHours(int clientId) {
        // Only count hours that haven't been attached to a prior invoice yet,
        // otherwise every new invoice re-bills the client's entire lifetime total.
        String query = "SELECT COALESCE(SUM(t.duration_hours), 0) FROM time_entries t " +
                         "JOIN projects p ON t.project_id = p.id " +
                         "WHERE p.client_id = ? AND t.invoice_id IS NULL";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, clientId);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() ? rs.getDouble(1) : 0;
            }
        } catch (SQLException e) {
            return 0;
        }
    }

    private String generateInvoiceNumber() {
        String prefix = "INV-" + LocalDate.now().getYear() + "-";
        int next = 1;
        String query = "SELECT COUNT(*) FROM invoices WHERE invoice_number LIKE ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setString(1, prefix + "%");
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) next = rs.getInt(1) + 1;
            }
        } catch (SQLException ignored) {}
        return prefix + String.format("%03d", next);
    }

    private double parseAmount(String text) {
        if (text == null || text.isBlank()) return 0;
        try {
            return Double.parseDouble(text.trim().replace(",", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private record InvoiceForm(int clientId, double amount, String issueDate, String status) {}
}
