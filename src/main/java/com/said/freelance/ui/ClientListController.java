package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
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
import java.util.Optional;

public class ClientListController {

    @FXML private TableView<Client> clientTable;
    @FXML private TableColumn<Client, String> nameCol;
    @FXML private TableColumn<Client, String> emailCol;
    @FXML private TableColumn<Client, String> companyCol;
    @FXML private TableColumn<Client, Void> actionsCol;

    private ObservableList<Client> clientList = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        companyCol.setCellValueFactory(new PropertyValueFactory<>("company"));
        setupActionsColumn();
        clientTable.setPlaceholder(new Label("No clients yet — add your first one with the button above."));
        loadClients();
    }

    private void loadClients() {
        clientList.clear();
        String query = "SELECT * FROM clients ORDER BY name ASC";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {

            while (rs.next()) {
                clientList.add(new Client(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getString("email"),
                    rs.getString("company")
                ));
            }
            clientTable.setItems(clientList);

        } catch (SQLException e) {
            showError("Could not load clients", e.getMessage());
        }
    }

    private void setupActionsColumn() {
        Callback<TableColumn<Client, Void>, TableCell<Client, Void>> cellFactory = param -> new TableCell<>() {
            private final Button btnEdit = new Button("Edit");
            private final Button btnDelete = new Button("Delete");
            private final HBox pane = new HBox(10, btnEdit, btnDelete);

            {
                pane.setAlignment(Pos.CENTER);
                setAlignment(Pos.CENTER);
                btnEdit.getStyleClass().add("btn-secondary");
                btnDelete.getStyleClass().add("btn-danger");

                btnEdit.setOnAction(e -> {
                    Client client = getTableView().getItems().get(getIndex());
                    saveClient(client);
                });

                btnDelete.setOnAction(e -> deleteClient(getTableView().getItems().get(getIndex())));
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : pane);
            }
        };

        actionsCol.setCellFactory(cellFactory);
    }

    private void saveClient(Client existing) {
        Optional<ClientForm> form = showClientForm(existing);
        if (form.isEmpty()) return;

        ClientForm data = form.get();
        if (existing == null) {
            String query = "INSERT INTO clients (name, email, company) VALUES (?, ?, ?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {
                pstmt.setString(1, data.name());
                pstmt.setString(2, data.email());
                pstmt.setString(3, data.company());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                showError("Could not create client", sanitizeSqlError(e));
                return;
            }
        } else {
            String query = "UPDATE clients SET name = ?, email = ?, company = ? WHERE id = ?";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {
                pstmt.setString(1, data.name());
                pstmt.setString(2, data.email());
                pstmt.setString(3, data.company());
                pstmt.setInt(4, existing.getId());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                showError("Could not update client", sanitizeSqlError(e));
                return;
            }
        }
        loadClients();
    }

    private Optional<ClientForm> showClientForm(Client existing) {
        Dialog<ClientForm> dialog = new Dialog<>();
        dialog.setTitle(existing == null ? "New Client" : "Edit Client");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        com.said.freelance.util.UIUtils.applyTheme(dialog.getDialogPane());

        TextField nameField = new TextField(existing != null ? existing.getName() : "");
        TextField emailField = new TextField(existing != null ? existing.getEmail() : "");
        TextField companyField = new TextField(existing != null ? existing.getCompany() : "");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(10));
        grid.add(new Label("Name *"), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(new Label("Email"), 0, 1);
        grid.add(emailField, 1, 1);
        grid.add(new Label("Company"), 0, 2);
        grid.add(companyField, 1, 2);
        dialog.getDialogPane().setContent(grid);

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.getStyleClass().addAll("button", "accent");
        okButton.setDisable(nameField.getText().trim().isEmpty());
        nameField.textProperty().addListener((obs, old, val) ->
            okButton.setDisable(val == null || val.trim().isEmpty()));

        // Block the dialog from closing on an invalid email instead of
        // silently accepting anything - consuming the ActionEvent here
        // prevents Dialog's default close-on-OK behavior.
        okButton.addEventFilter(ActionEvent.ACTION, event -> {
            String email = emailField.getText().trim();
            if (!email.isEmpty() && !email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
                showError("Validation Error", "Please enter a valid email address, or leave it blank.");
                event.consume();
            }
        });

        dialog.setResultConverter(button -> {
            if (button != ButtonType.OK) return null;
            String name = nameField.getText().trim();
            if (name.isEmpty()) return null;
            return new ClientForm(name, emailField.getText().trim(), companyField.getText().trim());
        });

        return dialog.showAndWait();
    }

    private void deleteClient(Client client) {
        boolean confirmed = com.said.freelance.util.UIUtils.showConfirmation(
            "Confirm Delete", "Delete client " + client.getName() + "?");
        if (!confirmed) return;

        String query = "DELETE FROM clients WHERE id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query)) {
            pstmt.setInt(1, client.getId());
            pstmt.executeUpdate();
            loadClients();
        } catch (SQLException e) {
            showError("Could not delete client",
                "This client may have linked projects or invoices. Remove those first.");
        }
    }

    @FXML
    private void handleNewClient(ActionEvent event) {
        saveClient(null);
    }

    private void showError(String title, String message) {
        com.said.freelance.util.UIUtils.showError(title, message);
    }

    /**
     * Turns a raw SQLException message (which can leak SQLite's exact
     * constraint/column wording) into something a user can actually act on.
     * Only string-matches on "UNIQUE" since that's the specific constraint
     * this table can trigger (clients.name/email aren't unique-constrained
     * currently, but this stays generically safe if that changes) - falls
     * back to a generic message for anything else rather than guessing at
     * other SQLite wording.
     */
    private String sanitizeSqlError(SQLException e) {
        String msg = e.getMessage();
        if (msg != null && msg.contains("UNIQUE")) {
            return "A client with this information already exists.";
        }
        return "An unexpected database error occurred. Please try again.";
    }

    private record ClientForm(String name, String email, String company) {}
}
