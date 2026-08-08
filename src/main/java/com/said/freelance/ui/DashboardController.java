package com.said.freelance.ui;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import com.said.freelance.util.UIUtils;
import javafx.application.Application;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.util.List;

public class DashboardController {
    @FXML private BorderPane rootPane;
    @FXML private StackPane contentArea;
    @FXML private Button navHome;
    @FXML private Button navClients;
    @FXML private Button navProjects;
    @FXML private Button navTimeTracker;
    @FXML private Button navInvoices;
    @FXML private Button themeToggleBtn;

    private boolean isLightMode = false;
    private double xOffset = 0;
    private double yOffset = 0;

    @FXML
    public void initialize() {
        showHome();
    }

    @FXML private void showHome() { setActiveNav(navHome); loadView("/fxml/home.fxml"); }
    @FXML private void showClients() { setActiveNav(navClients); loadView("/fxml/clients.fxml"); }
    @FXML private void showProjects() { setActiveNav(navProjects); loadView("/fxml/project-detail.fxml"); }
    @FXML private void showTimeTracker() { setActiveNav(navTimeTracker); loadView("/fxml/time-tracker.fxml"); }
    @FXML private void showInvoices() { setActiveNav(navInvoices); loadView("/fxml/invoice.fxml"); }

    @FXML
    private void toggleTheme() {
        isLightMode = !isLightMode;
        Application.setUserAgentStylesheet(
                isLightMode ? new PrimerLight().getUserAgentStylesheet()
                        : new PrimerDark().getUserAgentStylesheet());
        themeToggleBtn.setText(isLightMode ? "Dark Mode" : "Light Mode");
    }

    @FXML
    private void handleMousePressed(MouseEvent event) {
        xOffset = event.getSceneX();
        yOffset = event.getSceneY();
    }

    @FXML
    private void handleMouseDragged(MouseEvent event) {
        Stage stage = (Stage) rootPane.getScene().getWindow();
        stage.setX(event.getScreenX() - xOffset);
        stage.setY(event.getScreenY() - yOffset);
    }

    @FXML private void minimizeApp() { ((Stage) rootPane.getScene().getWindow()).setIconified(true); }

    @FXML private void maximizeApp() {
        Stage stage = (Stage) rootPane.getScene().getWindow();
        stage.setMaximized(!stage.isMaximized());
    }

    @FXML private void closeApp() {
        Stage stage = (Stage) rootPane.getScene().getWindow();
        stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
    }

    private void setActiveNav(Button active) {
        for (Button btn : List.of(navHome, navClients, navProjects, navTimeTracker, navInvoices)) {
            btn.getStyleClass().remove("sidebar-btn-active");
        }
        active.getStyleClass().add("sidebar-btn-active");
    }

    private void loadView(String fxml) {
        try {
            java.net.URL url = getClass().getResource(fxml);
            if (url == null) {
                UIUtils.showError("Missing File",
                        "Cannot find: " + fxml + "\nMake sure it is exactly in src/main/resources/fxml/");
                return;
            }
            Node view = FXMLLoader.load(url);
            contentArea.getChildren().setAll(view);
        } catch (Exception e) {
            UIUtils.showError("Crash Loading UI", "Failed to load: " + fxml + "\nError: " + e.getMessage());
        }
    }
}
