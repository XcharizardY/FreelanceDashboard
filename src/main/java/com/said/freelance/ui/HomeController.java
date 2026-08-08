package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.util.UIUtils;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public class HomeController {
    @FXML private Label activeProjectsLabel;
    @FXML private Label unbilledHoursLabel;
    @FXML private Label pendingRevenueLabel;
    @FXML private Label dateSubtitle;

    @FXML
    public void initialize() {
        dateSubtitle.setText(LocalDate.now().format(
                DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")) + " · Your freelance metrics at a glance");
        loadMetrics();
    }

    private void loadMetrics() {
        try (Connection conn = DatabaseConnection.getConnection(); Statement stmt = conn.createStatement()) {

            ResultSet rsProjects = stmt.executeQuery("SELECT COUNT(*) AS total FROM projects WHERE status = 'Active'");
            if (rsProjects.next()) {
                activeProjectsLabel.setText(String.valueOf(rsProjects.getInt("total")));
            }

            ResultSet rsHours = stmt.executeQuery(
                    "SELECT COALESCE(SUM(hours), 0) AS total FROM time_entries WHERE billed = 0 OR billed IS NULL");
            if (rsHours.next()) {
                unbilledHoursLabel.setText(String.format("%.1f", rsHours.getDouble("total")));
            }

            ResultSet rsRevenue = stmt.executeQuery(
                    "SELECT COALESCE(SUM(amount), 0) AS total FROM invoices WHERE status = 'Pending'");
            if (rsRevenue.next()) {
                pendingRevenueLabel.setText(String.format("$%.2f", rsRevenue.getDouble("total")));
            }

        } catch (Exception e) {
            UIUtils.showDatabaseError("load dashboard metrics", e);
        }
    }
}
