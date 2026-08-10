package com.said.freelance;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class Main extends Application {

    @Override
    public void start(Stage primaryStage) {
        try {
            // Load the global application shell
            Parent root = FXMLLoader.load(getClass().getResource("/fxml/dashboard.fxml"));
            
            Scene scene = new Scene(root, 1080, 720);
            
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