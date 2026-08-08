package com.said.freelance.util;

import javafx.application.Platform;
import javafx.scene.control.Alert;

public class UIUtils {
    
    /**
     * Displays a clean, professional error popup on the main JavaFX thread.
     */
    public static void showError(String title, String message) {
        Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(message);
            alert.showAndWait();
        });
    }

    /**
     * Safely converts text input into a double for the database.
     * If the user inputs text instead of numbers, it catches it, shows an error popup, 
     * and stops the database query from running.
     */
    public static double parseSafeDouble(String value, String fieldName) throws NumberFormatException {
        if (value == null || value.trim().isEmpty()) {
            return 0.0;
        }
        
        try {
            // Strip out commas in case the user types "1,000" instead of "1000"
            return Double.parseDouble(value.replace(",", ""));
        } catch (NumberFormatException e) {
            showError("Invalid Input", fieldName + " must be a valid number. Please check your formatting.");
            throw e; 
        }
    }

    public static void showDatabaseError(String action, Exception e) {
        String detail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        showError("Database Error", "Could not " + action + ".\n" + detail);
    }
}
