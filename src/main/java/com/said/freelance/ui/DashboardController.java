package com.said.freelance.ui;

import com.said.freelance.dao.ProjectDocumentDao;
import com.said.freelance.model.PaymentEvent;
import com.said.freelance.model.ProjectDocument;
import com.said.freelance.service.DocumentWatcherService;
import com.said.freelance.service.PaymentEmailPoller;
import com.said.freelance.service.SystemTrayService;
import javafx.animation.PauseTransition;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class DashboardController {

    @FXML private VBox sidebar;
    @FXML private HBox dragRegion;
    @FXML private Button btnMinimize;
    @FXML private Button btnMaximize;
    @FXML private Button btnClose;

    @FXML private ToggleGroup navigationGroup;
    @FXML private ToggleButton btnHome;
    @FXML private ToggleButton btnClients;
    @FXML private ToggleButton btnProjects;
    @FXML private ToggleButton btnTime;
    @FXML private ToggleButton btnInvoices;
    @FXML private ToggleButton btnPlatforms;

    @FXML private StackPane contentArea;

    @FXML private Button btnNotifications;
    @FXML private Label notificationBadge;
    @FXML private VBox toastContainer;

    private final ProjectDocumentDao documentDao = new ProjectDocumentDao();
    private final DocumentWatcherService documentWatcherService = new DocumentWatcherService();
    private final PaymentEmailPoller paymentEmailPoller = new PaymentEmailPoller();
    private List<ProjectDocument> latestNewDocuments = List.of();
    private final Set<Integer> seenDocumentIds = new HashSet<>();

    private double xOffset = 0;
    private double yOffset = 0;

    @FXML
    public void initialize() {
        setupWindowControls();

        btnHome.setOnAction(e -> loadView("/fxml/home.fxml"));
        btnClients.setOnAction(e -> loadView("/fxml/clients.fxml"));
        btnProjects.setOnAction(e -> loadView("/fxml/project-detail.fxml"));
        btnTime.setOnAction(e -> loadView("/fxml/time-tracker.fxml"));
        btnInvoices.setOnAction(e -> loadView("/fxml/invoice.fxml"));
        btnPlatforms.setOnAction(e -> loadView("/fxml/imports.fxml"));

        loadView("/fxml/home.fxml");
        
        navigationGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal == null && oldVal != null) {
                oldVal.setSelected(true);
            }
        });

        setupDocumentWatcher();
        setupPaymentReconciler();
    }

    /**
     * Polls the connected mailbox (via PaymentEmailPoller / IMAP) every 60s
     * for new payment receipts and toasts anything newly recorded. Silently
     * does nothing each cycle if config/payment-email.properties hasn't been
     * set up yet - see PaymentEmailConfig. The DB write (and any resulting
     * invoice -> Paid transition) already happened on the background thread
     * before this callback fires, so this is purely presentation.
     */
    private void setupPaymentReconciler() {
        paymentEmailPoller.setPeriod(Duration.seconds(60));
        // An unexpected failure should delay the next poll, not silently
        // stop reconciliation for the rest of the session.
        paymentEmailPoller.setRestartOnFailure(true);
        paymentEmailPoller.setOnSucceeded(e -> {
            List<PaymentEvent> newEvents = paymentEmailPoller.getValue();
            if (newEvents == null) return;
            for (PaymentEvent event : newEvents) {
                showToast("Invoice " + event.getInvoiceNumber(), describePaymentEvent(event));
            }
        });
        paymentEmailPoller.setOnFailed(e ->
            System.err.println("PaymentEmailPoller failed: " + paymentEmailPoller.getException()));
        paymentEmailPoller.start();
    }

    private String describePaymentEvent(PaymentEvent event) {
        return switch (event.getStatus()) {
            case "MATCHED" -> event.getAmountFormatted() + " received - marked Paid.";
            case "PARTIAL" -> "Partial payment of " + event.getAmountFormatted() + " received - invoice still open.";
            case "UNMATCHED" -> "Payment received but no invoice matches " + event.getInvoiceNumber() + ".";
            case "REJECTED" -> "Ignored an invalid payment amount for " + event.getInvoiceNumber() + ".";
            default -> "Payment event recorded.";
        };
    }

    /**
     * Starts polling project_documents (written by FileOrganizerStealth) for
     * new rows every 10s, updates the bell badge, and pops a transient toast
     * for anything newly discovered since the last poll.
     */
    private void setupDocumentWatcher() {
        if (btnNotifications == null) return; // FXML not wired - skip silently

        documentDao.ensureSchema();

        btnNotifications.setOnAction(e -> showNotificationPopup());

        documentWatcherService.setPeriod(Duration.seconds(10));
        documentWatcherService.setRestartOnFailure(true);
        documentWatcherService.setOnSucceeded(e -> {
            List<ProjectDocument> newDocs = documentWatcherService.getValue();
            if (newDocs == null) return;

            // Track IDs rather than just a count: if a document is processed
            // externally (or in the popup) between polls, a count comparison
            // can miss the next genuinely new file.
            List<ProjectDocument> arrived = newDocs.stream()
                .filter(doc -> !seenDocumentIds.contains(doc.getId()))
                .toList();

            latestNewDocuments = newDocs;
            updateBadge(newDocs.size());

            if (!arrived.isEmpty()) {
                ProjectDocument mostRecent = arrived.get(0);
                String body = arrived.size() == 1
                    ? mostRecent.getDisplayLabel()
                    : arrived.size() + " files organized, latest: " + mostRecent.getFileName();
                showToast("Stealth Organizer", body);
            }

            seenDocumentIds.clear();
            newDocs.forEach(doc -> seenDocumentIds.add(doc.getId()));
        });
        documentWatcherService.setOnFailed(e ->
            System.err.println("DocumentWatcherService failed: " + documentWatcherService.getException()));
        documentWatcherService.start();
    }

    private void updateBadge(int count) {
        if (notificationBadge == null) return;
        notificationBadge.setText(count > 99 ? "99+" : String.valueOf(count));
        boolean show = count > 0;
        notificationBadge.setVisible(show);
        notificationBadge.setManaged(show);
    }

    private void showToast(String title, String body) {
        if (toastContainer == null) return;

        VBox card = new VBox();
        card.getStyleClass().add("toast-card");
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("toast-title");
        Label bodyLabel = new Label(body);
        bodyLabel.getStyleClass().add("toast-body");
        card.getChildren().addAll(titleLabel, bodyLabel);

        toastContainer.getChildren().add(card);

        // An in-app toast is invisible while the window is hidden in the
        // tray, so mirror it as a native OS balloon in that case only -
        // when the window is actually showing, the in-app toast above
        // already covers it and a second balloon would just be noise.
        if (toastContainer.getScene() != null) {
            Stage stage = (Stage) toastContainer.getScene().getWindow();
            if (stage != null && !stage.isShowing()) {
                SystemTrayService.getInstance().notify(title, body);
            }
        }

        PauseTransition dismiss = new PauseTransition(Duration.seconds(5));
        dismiss.setOnFinished(e -> toastContainer.getChildren().remove(card));
        dismiss.play();
    }

    private void showNotificationPopup() {
        Popup popup = new Popup();
        popup.setAutoHide(true);

        VBox list = new VBox(2);
        list.getStyleClass().add("notification-popup");
        list.setPrefWidth(300);

        if (latestNewDocuments.isEmpty()) {
            Label empty = new Label("No new files from Stealth Organizer.");
            empty.getStyleClass().add("notification-empty");
            list.getChildren().add(empty);
        } else {
            for (ProjectDocument doc : latestNewDocuments) {
                Label item = new Label(doc.getDisplayLabel());
                item.getStyleClass().add("notification-item");
                item.setMaxWidth(Double.MAX_VALUE);
                item.setOnMouseClicked(ev -> openDocument(doc, popup));
                list.getChildren().add(item);
            }
        }

        popup.getContent().add(list);

        if (btnNotifications.getScene() == null) return;
        var bounds = btnNotifications.localToScreen(btnNotifications.getBoundsInLocal());
        if (bounds == null) return;
        popup.show(btnNotifications.getScene().getWindow(), bounds.getMinX() - 250, bounds.getMaxY() + 6);
    }

    /** Opens the routed file with the OS default handler and marks it seen. */
    private void openDocument(ProjectDocument doc, Popup popup) {
        File file = new File(doc.getFilePath());
        try {
            if (file.exists() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file);
            } else {
                System.err.println("Cannot open document, file missing or desktop open unsupported: " + doc.getFilePath());
            }
        } catch (IOException ex) {
            System.err.println("Failed to open " + doc.getFilePath() + ": " + ex.getMessage());
        } finally {
            documentDao.markProcessed(doc.getId());

            // Reflect the change immediately rather than waiting up to 10s
            // for the next poll to notice the row is no longer 'NEW'.
            latestNewDocuments = latestNewDocuments.stream()
                .filter(d -> d.getId() != doc.getId())
                .toList();
            seenDocumentIds.remove(doc.getId());
            updateBadge(latestNewDocuments.size());

            popup.hide();
        }
    }

    private void setupWindowControls() {
        // Bind the same drag behavior to both the sidebar and the dedicated
        // top drag strip, so dragging isn't restricted to just the sidebar.
        makeDraggable(sidebar);
        makeDraggable(dragRegion);

        SystemTrayService tray = SystemTrayService.getInstance();

        // initialize() runs before the FXML root is attached to a Scene, so
        // the Stage only becomes available once the scene property is set.
        // The window is undecorated, but Alt+F4 still fires a close request;
        // keep the same "minimize to tray" behavior instead of leaving a
        // running process with no visible window and no way back.
        btnClose.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null && newScene.getWindow() instanceof Stage stage) {
                stage.setOnCloseRequest(event -> {
                    if (tray.isInstalled()) {
                        event.consume();
                        tray.minimizeToTray();
                    }
                });
            }
        });

        btnClose.setOnAction(e -> {
            Stage stage = (Stage) btnClose.getScene().getWindow();
            if (tray.isInstalled()) {
                // Hide to the tray instead of quitting - the background
                // pollers (payment reconciler, document watcher) keep
                // running either way, so tray-minimizing is what actually
                // lets their notifications still reach you.
                tray.minimizeToTray();
            } else {
                stage.close();
            }
        });
        btnMinimize.setOnAction(e -> ((Stage) btnMinimize.getScene().getWindow()).setIconified(true));
        btnMaximize.setOnAction(e -> {
            Stage stage = (Stage) btnMaximize.getScene().getWindow();
            stage.setMaximized(!stage.isMaximized());
        });
    }

    private void makeDraggable(javafx.scene.Node node) {
        node.setOnMousePressed(event -> {
            xOffset = event.getSceneX();
            yOffset = event.getSceneY();
        });
        node.setOnMouseDragged(event -> {
            Stage stage = (Stage) node.getScene().getWindow();
            stage.setX(event.getScreenX() - xOffset);
            stage.setY(event.getScreenY() - yOffset);
        });
    }

    private void loadView(String fxmlPath) {
        java.net.URL resource = getClass().getResource(fxmlPath);
        if (resource == null) {
            System.err.println("CRITICAL UI ERROR: Missing view resource " + fxmlPath);
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(resource);
            Node view = loader.load();
            contentArea.getChildren().setAll(view);
        } catch (IOException e) {
            System.err.println("CRITICAL UI ERROR: Failed to load " + fxmlPath);
            e.printStackTrace();
        }
    }
}