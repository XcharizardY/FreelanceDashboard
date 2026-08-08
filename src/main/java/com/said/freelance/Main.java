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

import javax.imageio.ImageIO;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class Main extends Application {

    private Stage mainStage;
    private TrayIcon trayIcon;

    @Override
    public void start(Stage primaryStage) throws Exception {
        this.mainStage = primaryStage;

        // 1. Initialize Database. If this fails, show a real dialog and exit cleanly
        //    instead of continuing with an app that will fail confusingly on every screen.
        try {
            DatabaseConnection.initializeDatabase();
        } catch (RuntimeException e) {
            UIUtils.showError("Startup Error", e.getMessage());
            Platform.exit();
            return;
        }

        // 2. Initialize AtlantaFX modern engine (Dark mode by default)
        Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());

        // Prevents the app from completely closing when you click the 'X'
        Platform.setImplicitExit(false);

        // Kills the default Windows title bar for our custom frameless header
        primaryStage.initStyle(StageStyle.UNDECORATED);

        Parent root = FXMLLoader.load(getClass().getResource("/fxml/dashboard.fxml"));
        primaryStage.setTitle("Freelance Dashboard");

        // logo.png must be lowercase in src/main/resources to match this path -
        // classpath resource lookups are case-sensitive even on Windows/macOS.
        InputStream iconStream = getClass().getResourceAsStream("/logo.png");
        if (iconStream != null) {
            primaryStage.getIcons().add(new Image(iconStream));
        } else {
            System.err.println("logo.png not found on classpath; window icon skipped.");
        }

        primaryStage.setScene(new Scene(root, 1100, 720));

        setupSystemTray();

        // 3. Intercept the close request to hide to system tray instead
        primaryStage.setOnCloseRequest(event -> {
            event.consume();
            primaryStage.hide();

            if (trayIcon != null) {
                trayIcon.displayMessage("Freelance Dashboard", "Running in the background.", TrayIcon.MessageType.INFO);
            }
        });

        primaryStage.show();
    }

    private void backupDatabase() {
        try {
            Path source = Paths.get("freelance.db");
            if (Files.exists(source)) {
                File backupDir = new File(System.getProperty("user.home") + "/Desktop/Freelance_Backups");
                if (!backupDir.exists()) {
                    backupDir.mkdirs(); // mkdirs (not mkdir) in case "Desktop" itself doesn't exist yet
                }

                String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                Path dest = Paths.get(backupDir.getAbsolutePath() + "/freelance_backup_" + timestamp + ".db");

                Files.copy(source, dest, StandardCopyOption.REPLACE_EXISTING);
                System.out.println("Database safely backed up to: " + dest.toString());
            }
        } catch (Exception e) {
            System.err.println("CRITICAL: Failed to backup database.");
            e.printStackTrace();
        }
    }

    private void setupSystemTray() {
        if (!SystemTray.isSupported()) {
            System.out.println("System tray is not supported on this OS.");
            return;
        }

        try {
            // logo.png must be lowercase in src/main/resources to match this path.
            URL url = getClass().getResource("/logo.png");
            if (url == null) {
                System.err.println("Logo not found for system tray.");
                return;
            }

            java.awt.Image image = ImageIO.read(url);

            // Dynamically scale the icon for Windows/Mac system tray size
            int trayIconWidth = new TrayIcon(image).getSize().width;
            trayIcon = new TrayIcon(image.getScaledInstance(trayIconWidth, -1, java.awt.Image.SCALE_SMOOTH));
            trayIcon.setToolTip("Freelance Dashboard");

            PopupMenu popup = new PopupMenu();

            MenuItem openItem = new MenuItem("Open Dashboard");
            openItem.addActionListener(e -> Platform.runLater(() -> {
                mainStage.show();
                mainStage.toFront();
            }));

            MenuItem exitItem = new MenuItem("Exit");
            exitItem.addActionListener(e -> {
                backupDatabase(); // Triggers the automated backup right before killing the app
                SystemTray.getSystemTray().remove(trayIcon);
                Platform.exit();
                System.exit(0);
            });

            popup.add(openItem);
            popup.addSeparator();
            popup.add(exitItem);

            trayIcon.setPopupMenu(popup);

            // Double-clicking the tray icon opens the app
            trayIcon.addActionListener(e -> Platform.runLater(() -> {
                mainStage.show();
                mainStage.toFront();
            }));

            SystemTray.getSystemTray().add(trayIcon);

        } catch (Exception e) {
            System.err.println("Failed to initialize system tray.");
            e.printStackTrace();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
