package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import com.said.freelance.model.Invoice;
import com.said.freelance.util.UIUtils;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.print.PrinterJob;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Window;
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
        invoiceIdCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                // Full number always available on hover, regardless of
                // whether the column is wide enough to show it in full.
                setTooltip(empty || item == null ? null : new Tooltip(item));
            }
        });

        clientCol.setCellValueFactory(new PropertyValueFactory<>("clientName"));
        clientCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTooltip(empty || item == null ? null : new Tooltip(item));
            }
        });

        amountCol.setCellValueFactory(new PropertyValueFactory<>("amountFormatted"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("issueDate"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("status"));

        statusCol.setCellFactory(column -> new TableCell<>() {
            // A real pill Label as the cell's graphic, instead of coloring
            // the raw TableCell - a full-cell background stretches into an
            // ugly rectangle spanning the entire row height, while a Label
            // sized to its own text renders as an actual rounded badge.
            private final Label badge = new Label();
            {
                badge.getStyleClass().add("status-badge");
                setAlignment(Pos.CENTER);
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                badge.setText(item);
                badge.getStyleClass().removeAll(
                    "status-badge-draft", "status-badge-sent", "status-badge-paid",
                    "status-badge-overdue", "status-badge-cancelled"
                );
                switch (item.toLowerCase()) {
                    case "draft" -> badge.getStyleClass().add("status-badge-draft");
                    case "sent" -> badge.getStyleClass().add("status-badge-sent");
                    case "paid" -> badge.getStyleClass().add("status-badge-paid");
                    case "overdue" -> badge.getStyleClass().add("status-badge-overdue");
                    case "cancelled" -> badge.getStyleClass().add("status-badge-cancelled");
                }
                setGraphic(badge);
            }
        });

        setupActionsColumn();
        invoiceTable.setPlaceholder(new Label("No invoices yet — create one with the button above."));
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
            private final Button btnPrint = new Button("Print");
            private final Button btnDelete = new Button("Delete");
            private final HBox pane = new HBox(8, btnPaid, btnPrint, btnDelete);

            {
                pane.setAlignment(Pos.CENTER);
                setAlignment(Pos.CENTER);
                btnPaid.getStyleClass().add("btn-secondary");
                btnPrint.getStyleClass().add("btn-secondary");
                btnDelete.getStyleClass().add("btn-danger");

                btnPaid.setOnAction(e -> markPaid(getTableView().getItems().get(getIndex())));
                btnPrint.setOnAction(e -> printInvoice(getTableView().getItems().get(getIndex())));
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
        // Paid invoices are the risky case: deleting one sets its time
        // entries' invoice_id back to NULL (ON DELETE SET NULL), which puts
        // those hours back in the unbilled pool - they'd then show up again
        // on the next invoice for this client, effectively re-billing hours
        // that were already paid for. Deleting a Draft/Sent invoice doesn't
        // have this risk, since nothing was actually paid yet.
        String message = "Paid".equalsIgnoreCase(invoice.getStatus())
            ? "Delete invoice " + invoice.getInvoiceNumber() + "? This invoice is marked Paid - " +
              "its hours will become unbilled again and may appear on a future invoice for this client."
            : "Delete invoice " + invoice.getInvoiceNumber() + "?";

        boolean confirmed = UIUtils.showConfirmation("Confirm Delete", message);
        if (!confirmed) return;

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
        UIUtils.applyTheme(dialog.getDialogPane());

        Button clientBox = new Button();
        clientBox.setMaxWidth(Double.MAX_VALUE);
        clientBox.getStyleClass().add("combo-box");
        TextField amountField = new TextField();
        DatePicker datePicker = new DatePicker(LocalDate.now());
        Button statusBox = new Button();
        statusBox.setMaxWidth(Double.MAX_VALUE);
        statusBox.getStyleClass().add("combo-box");
        Label hoursLabel = new Label("Tracked hours: 0.0");
        Label amountHint = new Label();
        amountHint.setStyle("-fx-text-fill: -color-danger-fg; -fx-font-size: 11px;");

        UIUtils.populateDropdown(
            statusBox, java.util.List.of("Draft", "Sent"), s -> s, "Draft", s -> {}
        );

        Client firstClient = clientList.isEmpty() ? null : clientList.get(0);
        UIUtils.populateDropdown(
            clientBox, clientList, Client::getName, firstClient,
            client -> {
                if (client != null) {
                    hoursLabel.setText("Tracked hours: " + String.format("%.1f", getTrackedHours(client.getId())));
                }
            }
        );
        if (firstClient != null) {
            hoursLabel.setText("Tracked hours: " + String.format("%.1f", getTrackedHours(firstClient.getId())));
        }

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Client *"), 0, 0);
        grid.add(clientBox, 1, 0);
        grid.add(new Label("Amount *"), 0, 1);
        grid.add(amountField, 1, 1);
        grid.add(amountHint, 1, 2);
        grid.add(new Label("Issue Date"), 0, 3);
        grid.add(datePicker, 1, 3);
        grid.add(new Label("Status"), 0, 4);
        grid.add(statusBox, 1, 4);
        grid.add(hoursLabel, 1, 5);
        dialog.getDialogPane().setContent(grid);

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.getStyleClass().addAll("button", "accent");
        Runnable validate = () -> {
            Client selected = UIUtils.getDropdownValue(clientBox);
            double amount = parseAmount(amountField.getText());
            boolean valid = selected != null && amount > 0;
            okButton.setDisable(!valid);

            // Explain WHY the OK button is disabled instead of leaving the
            // user to guess (e.g. typing "$500" silently parses to 0).
            String text = amountField.getText();
            if (text != null && !text.isBlank() && amount <= 0) {
                amountHint.setText("Enter a number only, e.g. 500 - no currency symbols.");
            } else {
                amountHint.setText("");
            }
        };
        // Re-validate whenever the client dropdown selection changes too -
        // populateDropdown's onSelect callback already updates hoursLabel,
        // so just piggyback validation onto the same text property change.
        amountField.textProperty().addListener((o, a, b) -> validate.run());
        clientBox.textProperty().addListener((o, a, b) -> validate.run());
        validate.run();

        dialog.setResultConverter(button -> {
            if (button != ButtonType.OK) return null;
            Client client = UIUtils.getDropdownValue(clientBox);
            double amount = parseAmount(amountField.getText());
            if (client == null || amount <= 0) return null;
            String date = datePicker.getValue() != null
                ? datePicker.getValue().format(DateTimeFormatter.ISO_LOCAL_DATE)
                : LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
            String status = UIUtils.<String>getDropdownValue(statusBox);
            return new InvoiceForm(client.getId(), amount, date, status != null ? status : "Draft");
        });

        Optional<InvoiceForm> result = dialog.showAndWait();
        if (result.isEmpty()) return;

        InvoiceForm form = result.get();
        String invoiceNumber = generateInvoiceNumber();

        String query = "INSERT INTO invoices (invoice_number, client_id, amount, issue_date, status) VALUES (?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseConnection.getConnection()) {
            // Insert the invoice and attach the unbilled hours atomically: a
            // failure halfway through must not leave an invoice with its
            // hours still marked as unbilled (which would re-bill them).
            conn.setAutoCommit(false);
            try {
                int newInvoiceId;
                try (PreparedStatement pstmt = conn.prepareStatement(query, java.sql.Statement.RETURN_GENERATED_KEYS)) {
                    pstmt.setString(1, invoiceNumber);
                    pstmt.setInt(2, form.clientId());
                    pstmt.setDouble(3, form.amount());
                    pstmt.setString(4, form.issueDate());
                    pstmt.setString(5, form.status());
                    pstmt.executeUpdate();

                    try (ResultSet keys = pstmt.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("The database did not return the new invoice id.");
                        }
                        newInvoiceId = keys.getInt(1);
                    }
                }

                markHoursAsBilled(conn, form.clientId(), newInvoiceId);
                conn.commit();
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }

            loadInvoices();
        } catch (SQLException e) {
            showError("Could not create invoice", sanitizeSqlError(e));
        }
    }

    /**
     * Turns a raw SQLException message (which can leak SQLite's exact
     * constraint/column wording) into something a user can actually act on.
     */
    private String sanitizeSqlError(SQLException e) {
        String msg = e.getMessage();
        if (msg != null && msg.contains("UNIQUE")) {
            return "An invoice with this number already exists. Please try again.";
        }
        return "An unexpected database error occurred. Please try again.";
    }

    /**
     * Attaches every currently-unbilled time entry for this client's projects
     * to the newly created invoice, so future invoices won't double-count them.
     */
    private void markHoursAsBilled(Connection conn, int clientId, int invoiceId) throws SQLException {
        String query = "UPDATE time_entries SET invoice_id = ? " +
                       "WHERE invoice_id IS NULL AND project_id IN " +
                       "(SELECT id FROM projects WHERE client_id = ?)";
        try (PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, invoiceId);
            pstmt.setInt(2, clientId);
            pstmt.executeUpdate();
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
        int maxSeq = 0;
        // Find the highest existing sequence number rather than counting
        // rows - COUNT(*) breaks after any deletion (e.g. delete invoice
        // #002 of 3, count drops to 2, next generated is "003" which still
        // exists as invoice #3 - UNIQUE constraint violation).
        String query = "SELECT invoice_number FROM invoices WHERE invoice_number LIKE ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setString(1, prefix + "%");
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    String num = rs.getString(1);
                    if (num == null || num.length() <= prefix.length()) continue;
                    try {
                        int seq = Integer.parseInt(num.substring(prefix.length()));
                        if (seq > maxSeq) maxSeq = seq;
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (SQLException ignored) {}
        return prefix + String.format("%03d", maxSeq + 1);
    }

    private double parseAmount(String text) {
        if (text == null || text.isBlank()) return 0;
        try {
            double amount = Double.parseDouble(text.trim().replace(",", ""));
            // Reject NaN/Infinity (e.g. "1e309") so they can never reach SQLite.
            return Double.isFinite(amount) ? amount : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Prints an invoice via the OS print dialog using JavaFX's built-in
     * PrinterJob - no new dependency needed. On Windows, choosing
     * "Microsoft Print to PDF" from that dialog saves it as an actual PDF.
     */
    private void printInvoice(Invoice invoice) {
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            showError("Could not print", "No printer service is available on this system.");
            return;
        }

        Window owner = invoiceTable.getScene() != null ? invoiceTable.getScene().getWindow() : null;
        boolean proceed = job.showPrintDialog(owner);
        if (!proceed) return;

        VBox sheet = buildInvoiceSheet(invoice);
        // Lay it out at the printable page size before rendering.
        sheet.setPrefWidth(job.getJobSettings().getPageLayout().getPrintableWidth());
        sheet.applyCss();
        sheet.layout();

        boolean success = job.printPage(sheet);
        if (success) {
            job.endJob();
        } else {
            showError("Print failed", "The print job could not be completed.");
        }
    }

    private VBox buildInvoiceSheet(Invoice invoice) {
        Label title = new Label("Freelance OS");
        title.setFont(Font.font("Segoe UI", FontWeight.BOLD, 22));

        Label invoiceNum = new Label("Invoice " + invoice.getInvoiceNumber());
        invoiceNum.setFont(Font.font("Segoe UI", FontWeight.BOLD, 16));

        GridPane details = new GridPane();
        details.setHgap(12);
        details.setVgap(8);
        details.setPadding(new Insets(20, 0, 20, 0));
        details.addRow(0, new Label("Bill To:"), new Label(invoice.getClientName()));
        details.addRow(1, new Label("Issue Date:"), new Label(invoice.getIssueDate()));
        details.addRow(2, new Label("Status:"), new Label(invoice.getStatus()));
        details.addRow(3, new Label("Amount Due:"), new Label(invoice.getAmountFormatted()));

        VBox sheet = new VBox(10, title, invoiceNum, details);
        sheet.setPadding(new Insets(40));
        sheet.setStyle("-fx-background-color: white;");
        title.setStyle("-fx-text-fill: #7F0002;");
        return sheet;
    }

    private void showError(String title, String message) {
        UIUtils.showError(title, message);
    }

    private record InvoiceForm(int clientId, double amount, String issueDate, String status) {}
}
