package com.said.freelance.ui;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.StackPane;
import java.io.IOException;

public class DashboardController {

    @FXML private ToggleGroup navigationGroup;
    @FXML private ToggleButton btnHome;
    @FXML private ToggleButton btnClients;
    @FXML private ToggleButton btnProjects;
    @FXML private ToggleButton btnTime;
    @FXML private ToggleButton btnInvoices;
    
    @FXML private StackPane contentArea;

    @FXML
    public void initialize() {
        // 1. Wire up the navigation buttons to load their specific views
        btnHome.setOnAction(e -> loadView("/fxml/home.fxml"));
        btnClients.setOnAction(e -> loadView("/fxml/clients.fxml"));
        btnProjects.setOnAction(e -> loadView("/fxml/project-detail.fxml"));
        btnTime.setOnAction(e -> loadView("/fxml/time-tracker.fxml"));
        btnInvoices.setOnAction(e -> loadView("/fxml/invoice.fxml"));

        // 2. Load the initial default view
        loadView("/fxml/home.fxml");
        
        // 3. Prevent the user from un-toggling the currently selected button
        navigationGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal == null && oldVal != null) {
                oldVal.setSelected(true);
            }
        });
    }

    private void loadView(String fxmlPath) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(fxmlPath));
            Node view = loader.load();
            
            // This is the fix for overlapping views. 
            // setAll() clears out the old nodes in the StackPane and replaces them with the new one.
            contentArea.getChildren().setAll(view);
            
        } catch (IOException e) {
            e.printStackTrace();
            System.err.println("Failed to load view: " + fxmlPath);
        }
    }
}