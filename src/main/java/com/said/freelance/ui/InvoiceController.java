package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.dao.InvoiceDao;
import com.said.freelance.dao.PaymentEventDao;
import com.said.freelance.model.Client;
import com.said.freelance.model.Invoice;
import com.said.freelance.model.TimeEntry;
import com.said.freelance.util.Money;
import com.said.freelance.util.UIUtils;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.print.PrinterJob;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxListCell;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Window;
import javafx.util.Callback;
import javafx.util.StringConverter;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

public class InvoiceController {

    private final InvoiceDao invoiceDao = new InvoiceDao();
    private final PaymentEventDao paymentEventDao = new PaymentEventDao();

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
        if ("Paid".equalsIgnoreCase(invoice.getStatus())) {
            return;
        }
        boolean confirmed = UIUtils.showConfirmation("Confirm Payment",
            "Mark " + invoice.getInvoiceNumber() + " as Paid for " + invoice.getAmountFormatted() +
            "?\n\nThis records a manual payment in the ledger so the same balance cannot be collected twice.");
        if (!confirmed) {
            return;
        }
        if (!paymentEventDao.recordManualPayment(invoice.getId())) {
            showError("Could not mark invoice paid", "The invoice could not be updated. Reload and try again.");
            return;
        }
        loadInvoices();
    }

    private void deleteInvoice(Invoice invoice) {
        // A paid invoice is a financial record. Deleting it would orphan the
        // payment ledger, so it must be corrected through the ledger instead.
        if ("Paid".equalsIgnoreCase(invoice.getStatus())) {
            UIUtils.showWarning("Paid invoice cannot be deleted",
                "Invoice " + invoice.getInvoiceNumber() + " has been paid. Paid invoices are kept as a " +
                "permanent billing record. Create a credit note or adjust the payment ledger instead.");
            return;
        }

        boolean confirmed = UIUtils.showConfirmation("Confirm Delete",
            "Delete invoice " + invoice.getInvoiceNumber() + "?\n\n" +
            "Any time entries attached to it will return to the unbilled pool.");
        if (!confirmed) return;

        try {
            invoiceDao.deleteInvoice(invoice.getId());
            loadInvoices();
        } catch (SQLException e) {
            showError("Could not delete invoice", sanitizeSqlError(e));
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
        amountField.setPromptText("e.g. 500.00");
        DatePicker datePicker = new DatePicker(LocalDate.now());
        Button statusBox = new Button();
        statusBox.setMaxWidth(Double.MAX_VALUE);
        statusBox.getStyleClass().add("combo-box");
        Label amountHint = new Label();
        amountHint.setStyle("-fx-text-fill: -color-danger-fg; -fx-font-size: 11px;");

        ListView<TimeEntry> entryList = new ListView<>();
        entryList.setPrefHeight(190);
        entryList.setPlaceholder(new Label("No unbilled time for this client."));
        Label selectionLabel = new Label();
        Set<Integer> selectedIds = new HashSet<>();
        Map<Integer, BooleanProperty> checked = new HashMap<>();

        Button selectAllButton = new Button("Select all");
        Button selectNoneButton = new Button("Select none");
        selectAllButton.getStyleClass().add("btn-secondary");
        selectNoneButton.getStyleClass().add("btn-secondary");
        HBox selectionButtons = new HBox(8, selectAllButton, selectNoneButton);
        VBox timeSection = new VBox(6,
            new Label("Unbilled time (select exactly what this invoice covers)"),
            entryList, selectionLabel, selectionButtons);
        timeSection.setMaxWidth(Double.MAX_VALUE);

        UIUtils.populateDropdown(
            statusBox, List.of("Draft", "Sent"), s -> s, "Draft", s -> {}
        );

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.getStyleClass().addAll("button", "accent");

        Runnable updateSummary = () -> {
            double selectedHours = entryList.getItems().stream()
                .filter(entry -> selectedIds.contains(entry.getId()))
                .mapToDouble(TimeEntry::getDurationHours)
                .sum();
            double availableHours = entryList.getItems().stream()
                .mapToDouble(TimeEntry::getDurationHours)
                .sum();
            selectionLabel.setText(Money.formatHours(selectedHours) + " selected of "
                + Money.formatHours(availableHours) + " available");
        };

        java.util.function.Function<TimeEntry, BooleanProperty> selectedProperty = entry ->
            checked.computeIfAbsent(entry.getId(), id -> {
                BooleanProperty property = new SimpleBooleanProperty(selectedIds.contains(id));
                property.addListener((obs, wasSelected, isSelected) -> {
                    if (isSelected) {
                        selectedIds.add(id);
                    } else {
                        selectedIds.remove(id);
                    }
                    updateSummary.run();
                });
                return property;
            });
        Callback<TimeEntry, ObservableValue<Boolean>> selectedCallback = entry -> selectedProperty.apply(entry);

        entryList.setCellFactory(CheckBoxListCell.forListView(selectedCallback, new StringConverter<>() {
            @Override
            public String toString(TimeEntry entry) {
                if (entry == null) return "";
                String date = entry.getCreatedAt() != null && entry.getCreatedAt().length() >= 10
                    ? entry.getCreatedAt().substring(0, 10) : "";
                String task = entry.getTaskDescription() == null ? "" : entry.getTaskDescription();
                return date + " · " + entry.getProjectName() + " · "
                    + Money.formatHours(entry.getDurationHours()) + " · " + task;
            }

            @Override
            public TimeEntry fromString(String string) {
                return null;
            }
        }));

        Runnable loadEntries = () -> {
            Client client = UIUtils.getDropdownValue(clientBox);
            selectedIds.clear();
            checked.clear();
            if (client == null) {
                entryList.getItems().clear();
                updateSummary.run();
                return;
            }
            try {
                List<TimeEntry> entries = invoiceDao.getUnbilledEntries(client.getId());
                entryList.getItems().setAll(entries);
            } catch (SQLException e) {
                entryList.getItems().clear();
                showError("Could not load unbilled time", e.getMessage());
            }
            updateSummary.run();
        };

        Runnable validate = () -> {
            Client selected = UIUtils.getDropdownValue(clientBox);
            OptionalDouble amount = Money.parse(amountField.getText());
            boolean valid = selected != null && amount.isPresent() && amount.getAsDouble() > 0;
            okButton.setDisable(!valid);

            String text = amountField.getText();
            if (text != null && !text.isBlank() && (amount.isEmpty() || amount.getAsDouble() <= 0)) {
                amountHint.setText("Enter an amount like 500 or 500.50.");
            } else {
                amountHint.setText("");
            }
        };

        selectAllButton.setOnAction(e -> entryList.getItems()
            .forEach(entry -> selectedProperty.apply(entry).set(true)));
        selectNoneButton.setOnAction(e -> entryList.getItems()
            .forEach(entry -> selectedProperty.apply(entry).set(false)));

        Client firstClient = clientList.get(0);
        UIUtils.populateDropdown(
            clientBox, clientList, Client::getName, firstClient,
            client -> {
                loadEntries.run();
                validate.run();
            }
        );
        loadEntries.run();

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.setPrefWidth(540);
        grid.add(new Label("Client *"), 0, 0);
        grid.add(clientBox, 1, 0);
        grid.add(new Label("Amount *"), 0, 1);
        grid.add(amountField, 1, 1);
        grid.add(amountHint, 1, 2);
        grid.add(new Label("Issue Date"), 0, 3);
        grid.add(datePicker, 1, 3);
        grid.add(new Label("Status"), 0, 4);
        grid.add(statusBox, 1, 4);
        grid.add(timeSection, 0, 5, 2, 1);
        dialog.getDialogPane().setContent(grid);

        amountField.textProperty().addListener((o, a, b) -> validate.run());
        validate.run();

        dialog.setResultConverter(button -> {
            if (button != ButtonType.OK) return null;
            Client client = UIUtils.getDropdownValue(clientBox);
            OptionalDouble amount = Money.parse(amountField.getText());
            if (client == null || amount.isEmpty() || amount.getAsDouble() <= 0) return null;
            String date = datePicker.getValue() != null
                ? datePicker.getValue().format(DateTimeFormatter.ISO_LOCAL_DATE)
                : LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
            String status = UIUtils.<String>getDropdownValue(statusBox);
            return new InvoiceForm(client.getId(), Money.round(amount.getAsDouble()), date,
                status != null ? status : "Draft", new ArrayList<>(selectedIds));
        });

        Optional<InvoiceForm> result = dialog.showAndWait();
        if (result.isEmpty()) return;

        InvoiceForm form = result.get();
        try {
            invoiceDao.createInvoice(form.clientId(), form.amount(), form.issueDate(), form.status(),
                form.timeEntryIds());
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
        if (msg != null && msg.contains("recorded payments")) {
            return "This invoice has recorded payments and cannot be deleted. Keep it for your records.";
        }
        if (msg != null && msg.contains("selected time entries")) {
            return msg;
        }
        return "An unexpected database error occurred. Please try again.";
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

    private record InvoiceForm(int clientId, double amount, String issueDate, String status,
                               List<Integer> timeEntryIds) {}
}
