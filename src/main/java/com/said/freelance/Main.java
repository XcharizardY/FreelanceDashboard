package com.said.freelance;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.util.UIUtils;
import atlantafx.base.theme.PrimerDark;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class Main extends Application {

    private Stage mainStage;

    @Override
    public void start(Stage primaryStage) throws Exception {
        this.mainStage = primaryStage;

        try {
            DatabaseConnection.initializeDatabase();
        } catch (RuntimeException e) {
            UIUtils.showError("Startup Core Error", e.getMessage());
            Platform.exit();
            return;
        }

        Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());
        Platform.setImplicitExit(true);
        primaryStage.initStyle(StageStyle.UNDECORATED);

        Parent root = FXMLLoader.load(getClass().getResource("/fxml/dashboard.fxml"));
        primaryStage.setTitle("Freelance Dashboard Studio");

        InputStream iconStream = getClass().getResourceAsStream("/logo.png");
        if (iconStream != null) {
            primaryStage.getIcons().add(new Image(iconStream));
        }

        primaryStage.setScene(new Scene(root, 1100, 720));
        
        primaryStage.setOnCloseRequest(event -> {
            backupDatabase();
            Platform.exit();
        });

        primaryStage.show();
    }

    private void backupDatabase() {
        try {
            Path source = Paths.get(DatabaseConnection.getDatabasePath());
            if (Files.exists(source)) {
                File backupDir = new File(System.getProperty("user.home"), "Freelance_Backups");
                if (!backupDir.exists()) {
                    backupDir.mkdirs();
                }

                String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                Path dest = Paths.get(backupDir.getAbsolutePath(), "freelance_backup_" + timestamp + ".db");

                Files.copy(source, dest, StandardCopyOption.REPLACE_EXISTING);
                System.out.println("System rolling snapshot saved securely to: " + dest.toAbsolutePath());
            }
        } catch (Exception e) {
            System.err.println("CRITICAL: Failed to safely execute automated backup sequences: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}