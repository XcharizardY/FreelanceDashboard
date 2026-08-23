package com.said.freelance.service;

import javafx.application.Platform;
import javafx.stage.Stage;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.net.URL;

/**
 * Minimizes the app to the Windows system tray instead of quitting when the
 * custom title bar's close button is clicked, and lets DashboardController's
 * existing toasts (payment receipts, Stealth Organizer files) also surface
 * as native OS tray balloons while the window is hidden - since an in-app
 * toast is invisible if the Stage itself isn't showing.
 *
 * Built on java.awt.SystemTray/TrayIcon since JavaFX has no tray API of its
 * own; DashboardController already mixes in java.awt.Desktop elsewhere in
 * this codebase, so AWT interop on the classpath (no module-info here) is
 * already proven to work. The one thing that has to be set explicitly is
 * Platform.setImplicitExit(false) - without it, JavaFX tears down its
 * runtime (and the tray icon along with it) the instant the only Stage is
 * hidden, which defeats the entire point of "minimize to tray".
 */
public class SystemTrayService {

    private static final SystemTrayService INSTANCE = new SystemTrayService();

    private TrayIcon trayIcon;
    private Stage stage;
    private boolean installed = false;

    private SystemTrayService() {}

    public static SystemTrayService getInstance() {
        return INSTANCE;
    }

    /**
     * Sets up the tray icon for the given stage. Safe to call unconditionally
     * at startup: returns false (and changes nothing) on any desktop without
     * tray support, so callers should always check isInstalled() before
     * relying on minimizeToTray() actually hiding rather than closing.
     */
    public boolean install(Stage stage) {
        if (!SystemTray.isSupported()) {
            System.err.println("SystemTrayService: system tray not supported on this desktop - close will quit normally.");
            return false;
        }
        this.stage = stage;

        try {
            PopupMenu menu = new PopupMenu();

            MenuItem openItem = new MenuItem("Open Freelance OS");
            openItem.addActionListener(e -> Platform.runLater(this::showStage));
            menu.add(openItem);

            MenuItem exitItem = new MenuItem("Exit");
            exitItem.addActionListener(e -> Platform.runLater(this::exitApp));
            menu.add(exitItem);

            trayIcon = new TrayIcon(loadIconImage(), "Freelance OS", menu);
            trayIcon.setImageAutoSize(true);
            // On Windows, a single left-click on the tray icon fires
            // ACTION_PERFORMED (not just double-click) - restore the window
            // either way, matching how most tray apps behave.
            trayIcon.addActionListener(e -> Platform.runLater(this::showStage));

            SystemTray.getSystemTray().add(trayIcon);
            Platform.setImplicitExit(false);
            installed = true;
            return true;
        } catch (AWTException e) {
            System.err.println("SystemTrayService: could not add tray icon - " + e.getMessage());
            return false;
        }
    }

    private Image loadIconImage() {
        URL iconUrl = getClass().getResource("/logo.png");
        if (iconUrl != null) {
            return Toolkit.getDefaultToolkit().getImage(iconUrl);
        }
        // Fallback so a missing logo resource still yields a recognizable
        // (not a broken/blank) tray icon: a small solid brand-red square,
        // instead of failing the whole install() over a missing asset.
        BufferedImage fallback = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = fallback.createGraphics();
        g.setColor(new Color(0x7F, 0x00, 0x02));
        g.fillRoundRect(0, 0, 16, 16, 4, 4);
        g.dispose();
        return fallback;
    }

    /** Hides the window to the tray instead of quitting. Only meaningful if install() returned true. */
    public void minimizeToTray() {
        if (!installed || stage == null) return;
        stage.hide();
        notify("Freelance OS", "Still running in the tray - click the icon to reopen.");
    }

    private void showStage() {
        if (stage == null) return;
        stage.show();
        stage.toFront();
        stage.requestFocus();
    }

    private void exitApp() {
        if (trayIcon != null) SystemTray.getSystemTray().remove(trayIcon);
        Platform.exit();
        System.exit(0);
    }

    public boolean isInstalled() {
        return installed;
    }

    /** Shows a native OS balloon notification. No-ops safely if the tray wasn't installed. */
    public void notify(String title, String message) {
        if (!installed || trayIcon == null) return;
        trayIcon.displayMessage(title, message, TrayIcon.MessageType.INFO);
    }
}
