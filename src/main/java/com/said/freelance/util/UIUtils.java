package com.said.freelance.util;

import javafx.css.PseudoClass;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.geometry.Side;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

public class UIUtils {

    // Matches the pseudo-class DashboardController toggles on the main
    // window's root pane. Alert/Dialog windows are a completely separate
    // Scene/Stage, so neither app.css nor this pseudo-class reach them
    // automatically - both have to be attached explicitly per dialog.
    private static final PseudoClass DARK_BRAND = PseudoClass.getPseudoClass("dark-brand");
    private static final String APP_STYLESHEET =
        UIUtils.class.getResource("/css/app.css").toExternalForm();

    private static void styleDialog(DialogPane pane) {
        applyTheme(pane);
        // The default AlertType icon (question mark, warning triangle, etc.)
        // doesn't match the app's branding, so drop it in favor of a plain,
        // consistent dialog body.
        pane.setGraphic(null);
    }

    /**
     * Replaces the alert's one-line content text with a wrapped Label.
     * The default Alert label clips long messages with an ellipsis, which
     * hides the important part of warnings such as the paid-invoice delete
     * explanation.
     */
    private static void setWrappedMessage(Alert alert, String message) {
        Label label = new Label(message);
        label.setWrapText(true);
        label.setMaxWidth(460);
        alert.getDialogPane().setContent(label);
        alert.getDialogPane().setPrefWidth(500);
    }

    /**
     * Attaches app.css and the dark-brand palette to any DialogPane -
     * public so custom Dialog<T> forms built directly in controllers (e.g.
     * "Create Invoice", "New/Edit Client") can opt in too, not just the
     * Alert-based helpers below. Without this, a raw Dialog falls back to
     * AtlantaFX's completely unthemed defaults (including its default blue
     * accent instead of the app's red), since it's a separate Scene that
     * never inherits the main window's stylesheet on its own.
     */
    public static void applyTheme(DialogPane pane) {
        pane.getStylesheets().add(APP_STYLESHEET);
        pane.pseudoClassStateChanged(DARK_BRAND, true);
    }

    /**
     * Builds a reliably-rendering dropdown from a plain Button + ContextMenu
     * instead of ComboBox or MenuButton. History: ComboBox's text rendering
     * proved completely broken across seven combined fix attempts. Switching
     * to MenuButton (reasoning: it's a Button subclass) failed identically -
     * same invisible text, even for the default "Select..." placeholder.
     * That match strongly suggests AtlantaFX treats every "box with a
     * dropdown arrow" control (ComboBox, MenuButton, SplitMenuButton) as one
     * visual family sharing the same broken internal skin behavior, so
     * MenuButton never actually left the broken group - it just moved to a
     * different member of it.
     *
     * A plain Button has rendered text correctly everywhere in this app with
     * zero exceptions (Save, Delete, Print, every dialog button, etc.) and
     * has no arrow/popup-anchored skin of its own - a ContextMenu is a
     * completely separate popup, not part of the button's own rendering.
     * This is a structurally different control shape than the
     * ComboBox/MenuButton family, not just another styling attempt on it.
     *
     * The selected value is stored via setUserData()/getUserData() (a
     * generic slot every Node has) - use getDropdownValue() to read it back.
     */
    public static <T> void populateDropdown(Button button, List<T> items, Function<T, String> textFn,
                                              T initialSelection, Consumer<T> onSelect) {
        javafx.scene.control.Label arrow = new javafx.scene.control.Label("\u25BE"); // small down-triangle
        arrow.getStyleClass().add("dropdown-arrow-indicator");
        button.setGraphic(arrow);
        button.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);

        ContextMenu menu = new ContextMenu();
        for (T item : items) {
            MenuItem mi = new MenuItem(textFn.apply(item));
            mi.setOnAction(e -> {
                button.setText(textFn.apply(item));
                button.setUserData(item);
                onSelect.accept(item);
            });
            menu.getItems().add(mi);
        }
        button.setOnAction(e -> menu.show(button, Side.BOTTOM, 0, 0));

        if (initialSelection != null) {
            button.setText(textFn.apply(initialSelection));
            button.setUserData(initialSelection);
        } else {
            button.setText("Select...");
            button.setUserData(null);
        }
    }

    @SuppressWarnings("unchecked")
    public static <T> T getDropdownValue(Button button) {
        return (T) button.getUserData();
    }

    /** Clears a dropdown back to its unselected "Select..." state. */
    public static void clearDropdown(Button button) {
        button.setText("Select...");
        button.setUserData(null);
    }

    /**
     * Shows a standard error alert.
     */
    public static void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        setWrappedMessage(alert, message);
        styleDialog(alert.getDialogPane());

        Button ok = (Button) alert.getDialogPane().lookupButton(ButtonType.OK);
        if (ok != null) ok.getStyleClass().add("btn-secondary");

        alert.showAndWait();
    }

    /**
     * Shows a standard information alert.
     */
    public static void showInfo(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        setWrappedMessage(alert, message);
        styleDialog(alert.getDialogPane());

        Button ok = (Button) alert.getDialogPane().lookupButton(ButtonType.OK);
        if (ok != null) ok.getStyleClass().addAll("button", "accent");

        alert.showAndWait();
    }

    /**
     * Shows a standard warning alert.
     */
    public static void showWarning(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle(title);
        alert.setHeaderText(null);
        setWrappedMessage(alert, message);
        styleDialog(alert.getDialogPane());

        Button ok = (Button) alert.getDialogPane().lookupButton(ButtonType.OK);
        if (ok != null) ok.getStyleClass().add("btn-secondary");

        alert.showAndWait();
    }

    /**
     * Shows a confirmation dialog and returns true if the user clicked YES.
     * Styled as a destructive confirmation: YES is danger-red, NO is neutral -
     * matching the same convention used for row-level Delete buttons.
     */
    public static boolean showConfirmation(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "", ButtonType.YES, ButtonType.NO);
        alert.setTitle(title);
        alert.setHeaderText(null);
        setWrappedMessage(alert, message);
        styleDialog(alert.getDialogPane());

        Button yesBtn = (Button) alert.getDialogPane().lookupButton(ButtonType.YES);
        Button noBtn = (Button) alert.getDialogPane().lookupButton(ButtonType.NO);
        if (yesBtn != null) {
            yesBtn.getStyleClass().add("btn-danger");
            yesBtn.setDefaultButton(false);
        }
        if (noBtn != null) {
            noBtn.getStyleClass().add("btn-secondary");
            // Destructive action: both Enter and Escape must cancel, not delete.
            // Without an explicit cancel button, JavaFX can fall through to the
            // default action when Escape is pressed.
            noBtn.setDefaultButton(true);
            noBtn.setCancelButton(true);
        }

        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ButtonType.YES;
    }
}