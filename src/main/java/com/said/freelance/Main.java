package com.said.freelance;

import atlantafx.base.theme.PrimerDark;
import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.service.PaymentWebhookSandbox;
import com.said.freelance.service.SystemTrayService;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.net.URL;
import java.util.List;

public class Main extends Application {

    // Only binds to 127.0.0.1 and only if launched with
    // -Dpayment.qa.sandbox=true - see PaymentWebhookSandbox. Off by default.
    private final PaymentWebhookSandbox paymentWebhookSandbox = new PaymentWebhookSandbox();

    @Override
    public void start(Stage primaryStage) {
        try {
            DatabaseConnection.initialize();
        } catch (RuntimeException e) {
            showFatalError("Database Error", "Freelance OS could not open its local database.", e);
            return;
        }

        // QA-only and fail-soft: a port conflict here must not stop the app.
        paymentWebhookSandbox.startIfEnabled();

        try {
            Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());

            URL dashboardUrl = getClass().getResource("/fxml/dashboard.fxml");
            if (dashboardUrl == null) {
                throw new IllegalStateException("dashboard.fxml was not found on the classpath");
            }
            Parent root = FXMLLoader.load(dashboardUrl);
            Scene scene = new Scene(root, 1080, 720);

            // Brand the taskbar/window icon with the app's logo asset instead
            // of falling back to the default Java icon. Guarded defensively:
            // a missing/unresolvable icon resource should never take down the
            // whole application - worst case is just no custom icon.
            URL iconUrl = getClass().getResource("/logo.png");
            if (iconUrl != null) {
                primaryStage.getIcons().add(new Image(iconUrl.toExternalForm()));
            } else {
                System.err.println("Warning: /logo.png not found on classpath - using default window icon.");
            }

            // Remove the default Windows title bar.
            primaryStage.initStyle(StageStyle.UNDECORATED);

            primaryStage.setTitle("Freelance OS");
            primaryStage.setScene(scene);
            primaryStage.setMinWidth(900);
            primaryStage.setMinHeight(600);
            primaryStage.show();

            showStartupWarnings(primaryStage);

            // Lets the custom close button minimize to the tray instead of
            // quitting - see DashboardController's btnClose handler, which
            // checks SystemTrayService.getInstance().isInstalled() before
            // deciding whether to hide or actually close the window.
            SystemTrayService.getInstance().install(primaryStage);

        } catch (Exception e) {
            showFatalError("Startup Error", "Freelance OS could not open its main window.", e);
        }
    }

    /**
     * Database migration warnings used to go only to stderr, which a
     * double-click launch never shows. Display them once the main window is
     * visible so the user can act on the old file path.
     */
    private void showStartupWarnings(Stage owner) {
        List<String> warnings = DatabaseConnection.consumeStartupWarnings();
        if (warnings.isEmpty()) return;

        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.initOwner(owner);
        alert.setTitle("Freelance OS");
        alert.setHeaderText("Old database file found");
        alert.setContentText(String.join("\n\n", warnings));
        alert.showAndWait();
    }

    private void showFatalError(String title, String message, Exception error) {
        error.printStackTrace();
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Freelance OS");
        alert.setHeaderText(title);
        alert.setContentText(message + "\n\n" + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        alert.showAndWait();
    }

    @Override
    public void stop() {
        paymentWebhookSandbox.stop();
    }

    public static void main(String[] args) {
        launch(args);
    }
}