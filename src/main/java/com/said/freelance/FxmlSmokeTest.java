package com.said.freelance;

import com.said.freelance.dao.DatabaseConnection;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.stage.Stage;

public class FxmlSmokeTest extends Application {

    private static final String[] VIEWS = {
        "/fxml/dashboard.fxml",
        "/fxml/home.fxml",
        "/fxml/clients.fxml",
        "/fxml/project-detail.fxml",
        "/fxml/time-tracker.fxml",
        "/fxml/invoice.fxml"
    };

    @Override
    public void start(Stage stage) {
        try {
            DatabaseConnection.initialize();
            for (String view : VIEWS) {
                FXMLLoader.load(getClass().getResource(view));
                System.out.println("OK: " + view);
            }
            System.out.println("ALL VIEWS LOADED SUCCESSFULLY");
        } catch (Exception e) {
            System.err.println("FAILED: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
        Platform.exit();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
