package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.model.Client;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.util.Callback;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class ClientListController {

    // --- UI Components ---
    @FXML private TableView<Client> clientTable;
    @FXML private TableColumn<Client, String> nameCol;
    @FXML private TableColumn<Client, String> emailCol;
    @FXML private TableColumn<Client, String> companyCol;
    @FXML private TableColumn<Client, Void> actionsCol;

    // --- Data Model ---
    private ObservableList<Client> clientList = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        // 1. Map Table Columns to Client Model properties
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        companyCol.setCellValueFactory(new PropertyValueFactory<>("company"));

        // 2. Setup the Actions Column to hold buttons
        setupActionsColumn();

        // 3. Load Data from SQLite
        loadClients();
    }

    private void loadClients() {
        clientList.clear();
        String query = "SELECT * FROM clients ORDER BY name ASC";
        
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(query);
             ResultSet rs = pstmt.executeQuery()) {
            
            while (rs.next()) {
                Client client = new Client(
                    rs.getInt("id"),
                    rs.getString("name"),
                    rs.getString("email"),
                    rs.getString("company")
                );
                clientList.add(client);
            }
            clientTable.setItems(clientList);
            
        } catch (SQLException e) {
            e.printStackTrace();
            System.err.println("Error loading clients from database.");
        }
    }

    private void setupActionsColumn() {
        Callback<TableColumn<Client, Void>, TableCell<Client, Void>> cellFactory = new Callback<>() {
            @Override
            public TableCell<Client, Void> call(final TableColumn<Client, Void> param) {
                return new TableCell<>() {

                    private final Button btnEdit = new Button("Edit");
                    private final Button btnDelete = new Button("Delete");
                    private final HBox pane = new HBox(10, btnEdit, btnDelete);

                    {
                        // Apply your custom AtlantaFX CSS classes
                        btnEdit.getStyleClass().add("btn-secondary");
                        btnDelete.getStyleClass().add("btn-danger");

                        btnEdit.setOnAction((ActionEvent event) -> {
                            Client data = getTableView().getItems().get(getIndex());
                            System.out.println("Triggered Edit for: " + data.getName());
                            // TODO: Open an edit dialog or slide-out panel
                        });

                        btnDelete.setOnAction((ActionEvent event) -> {
                            Client data = getTableView().getItems().get(getIndex());
                            deleteClient(data);
                        });
                    }

                    @Override
                    public void updateItem(Void item, boolean empty) {
                        super.updateItem(item, empty);
                        if (empty) {
                            setGraphic(null);
                        } else {
                            setGraphic(pane);
                        }
                    }
                };
            }
        };

        actionsCol.setCellFactory(cellFactory);
    }

    private void deleteClient(Client client) {
        // Simple confirmation before deleting
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "Delete client " + client.getName() + "?", ButtonType.YES, ButtonType.NO);
        alert.showAndWait();

        if (alert.getResult() == ButtonType.YES) {
            String query = "DELETE FROM clients WHERE id = ?";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(query)) {
                
                pstmt.setInt(1, client.getId());
                pstmt.executeUpdate();
                
                // Refresh table
                loadClients();
                
            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
    }

    @FXML
    private void handleNewClient(ActionEvent event) {
        // Placeholder for creating a new client
        System.out.println("Triggered: Create New Client");
    }
}