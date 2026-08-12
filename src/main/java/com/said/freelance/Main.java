package com.said.freelance;

import atlantafx.base.theme.PrimerDark;
import com.said.freelance.dao.DatabaseConnection;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.net.URL;

public class Main extends Application {

    @Override
    public void start(Stage primaryStage) {
        try {
            DatabaseConnection.initialize();

            Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());

            Parent root = FXMLLoader.load(getClass().getResource("/fxml/dashboard.fxml"));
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

            // Remove the default Windows Title Bar
            primaryStage.initStyle(StageStyle.UNDECORATED);
            
            primaryStage.setTitle("Freelance OS");
            primaryStage.setScene(scene);
            primaryStage.setMinWidth(900);
            primaryStage.setMinHeight(600);
            primaryStage.show();
            
        } catch (Exception e) {
            e.printStackTrace();
            System.err.println("Fatal Error: Could not load dashboard.fxml");
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}