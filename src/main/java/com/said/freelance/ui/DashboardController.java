package com.said.freelance.ui;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import java.io.IOException;

public class DashboardController {

    @FXML private VBox sidebar;
    @FXML private Button btnMinimize;
    @FXML private Button btnMaximize;
    @FXML private Button btnClose;

    @FXML private ToggleGroup navigationGroup;
    @FXML private ToggleButton btnHome;
    @FXML private ToggleButton btnClients;
    @FXML private ToggleButton btnProjects;
    @FXML private ToggleButton btnTime;
    @FXML private ToggleButton btnInvoices;
    
    @FXML private Button btnThemeToggle;
    @FXML private StackPane contentArea;

    private double xOffset = 0;
    private double yOffset = 0;
    private boolean isDarkTheme = true;

    @FXML
    public void initialize() {
        setupWindowControls();

        btnHome.setOnAction(e -> loadView("/fxml/home.fxml"));
        btnClients.setOnAction(e -> loadView("/fxml/clients.fxml"));
        btnProjects.setOnAction(e -> loadView("/fxml/project-detail.fxml"));
        btnTime.setOnAction(e -> loadView("/fxml/time-tracker.fxml"));
        btnInvoices.setOnAction(e -> loadView("/fxml/invoice.fxml"));

        loadView("/fxml/home.fxml");
        
        navigationGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal == null && oldVal != null) {
                oldVal.setSelected(true);
            }
        });

        btnThemeToggle.setOnAction(e -> {
            isDarkTheme = !isDarkTheme;
            Application.setUserAgentStylesheet(isDarkTheme ? 
                new PrimerDark().getUserAgentStylesheet() : 
                new PrimerLight().getUserAgentStylesheet());
        });
    }

    private void setupWindowControls() {
        sidebar.setOnMousePressed(event -> {
            xOffset = event.getSceneX();
            yOffset = event.getSceneY();
        });
        sidebar.setOnMouseDragged(event -> {
            Stage stage = (Stage) sidebar.getScene().getWindow();
            stage.setX(event.getScreenX() - xOffset);
            stage.setY(event.getScreenY() - yOffset);
        });

        btnClose.setOnAction(e -> ((Stage) btnClose.getScene().getWindow()).close());
        btnMinimize.setOnAction(e -> ((Stage) btnMinimize.getScene().getWindow()).setIconified(true));
        btnMaximize.setOnAction(e -> {
            Stage stage = (Stage) btnMaximize.getScene().getWindow();
            stage.setMaximized(!stage.isMaximized());
        });
    }

    private void loadView(String fxmlPath) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(fxmlPath));
            Node view = loader.load();
            contentArea.getChildren().setAll(view);
        } catch (IOException e) {
            System.err.println("CRITICAL UI ERROR: Failed to load " + fxmlPath);
            e.printStackTrace();
        }
    }
}