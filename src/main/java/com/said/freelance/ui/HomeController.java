package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.util.UIUtils;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public class HomeController {
    @FXML private Label activeProjectsLabel;
    @FXML private Label weeklyHoursLabel;
    @FXML private Label monthlyRevenueLabel;
    @FXML private Label outstandingBalanceLabel;
    @FXML private Label dateSubtitle;
    
    @FXML private ListView<String> overdueInvoiceListView;
    @FXML private ListView<String> recentProjectsListView;

    @FXML
    public void initialize() {
        dateSubtitle.setText(LocalDate.now().format(
                DateTimeFormatter.ofPattern("EEEE, MMM dd, yyyy")) + " · Business Telemetry Stream");
        new Thread(this::loadTelemetryGridsBackground).start();
    }

    private void loadTelemetryGridsBackground() {
        int activeProjects = 0;
        double weeklyHours = 0.0;
        double monthlyRevenue = 0.0;
        double outstandingBalance = 0.0;
        
        ObservableList<String> overdueAlerts = FXCollections.observableArrayList();
        ObservableList<String> recentPipeline = FXCollections.observableArrayList();

        LocalDate now = LocalDate.now();
        String beginningOfMonth = now.withDayOfMonth(1).toString();
        String beginningOfWeek = now.minusDays(now.getDayOfWeek().getValue() - 1).toString();

        try (Connection conn = DatabaseConnection.getConnection()) {
            // 1. Calculate Active Projects Count
            String projectQuery = "SELECT COUNT(*) AS total FROM projects WHERE status = 'Active'";
            try (PreparedStatement pstmt = conn.prepareStatement(projectQuery);
                 ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) activeProjects = rs.getInt("total");
            }

            // 2. Compute Velocity Tracker (Current Calendar Week Time logs)
            String hoursQuery = "SELECT COALESCE(SUM(hours), 0) AS total FROM time_entries WHERE date >= ?";
            try (PreparedStatement pstmt = conn.prepareStatement(hoursQuery)) {
                pstmt.setString(1, beginningOfWeek);
                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) weeklyHours = rs.getDouble("total");
                }
            }

            // 3. Collect Paid Balances within Current Month
            String revenueQuery = "SELECT COALESCE(SUM(amount), 0) AS total FROM invoices WHERE status = 'Paid' AND date_paid >= ?";
            try (PreparedStatement pstmt = conn.prepareStatement(revenueQuery)) {
                pstmt.setString(1, beginningOfMonth);
                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) monthlyRevenue = rs.getDouble("total");
                }
            }

            // 4. Summarize Aggregate Unsettled Outstanding Liability Models
            String outstandingQuery = "SELECT COALESCE(SUM(amount), 0) AS total FROM invoices WHERE status IN ('Sent', 'Overdue')";
            try (PreparedStatement pstmt = conn.prepareStatement(outstandingQuery);
                 ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) outstandingBalance = rs.getDouble("total");
            }

            // 5. Query Overdue Invoices
            String overdueQuery = "SELECT invoice_number, amount, date_due FROM invoices WHERE status = 'Overdue' ORDER BY date_due ASC";
            try (PreparedStatement pstmt = conn.prepareStatement(overdueQuery);
                 ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    overdueAlerts.add(String.format("🚨 %s — Save Total: $%.2f (Due: %s)", 
                        rs.getString("invoice_number"), rs.getDouble("amount"), rs.getString("date_due")));
                }
            }
            if (overdueAlerts.isEmpty()) {
                overdueAlerts.add("✅ Clean Ledger: No outstanding invoices flagged overdue.");
            }

            // 6. Monitor Newly Appended Engagements Pipeline
            String pipelineQuery = "SELECT p.project_name, c.name FROM projects p JOIN clients c ON p.client_id = c.id ORDER BY p.id DESC LIMIT 5";
            try (PreparedStatement pstmt = conn.prepareStatement(pipelineQuery);
                 ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    recentPipeline.add(String.format("📁 %s (%s)", rs.getString("project_name"), rs.getString("name")));
                }
            }
            if (recentPipeline.isEmpty()) {
                recentPipeline.add("No projects recorded. Add a client to begin tracking.");
            }

            // Safe UI Dispatch Loop
            final int finalActiveProjects = activeProjects;
            final double finalWeeklyHours = weeklyHours;
            final double finalMonthlyRevenue = monthlyRevenue;
            final double finalOutstandingBalance = outstandingBalance;

            Platform.runLater(() -> {
                activeProjectsLabel.setText(String.valueOf(finalActiveProjects));
                weeklyHoursLabel.setText(String.format("%.1fh", finalWeeklyHours));
                monthlyRevenueLabel.setText(String.format("$%.2f", finalMonthlyRevenue));
                outstandingBalanceLabel.setText(String.format("$%.2f", finalOutstandingBalance));
                
                overdueInvoiceListView.setItems(overdueAlerts);
                recentProjectsListView.setItems(recentPipeline);
            });

        } catch (Exception e) {
            Platform.runLater(() -> UIUtils.showDatabaseError("stream live analytics telemetries", e));
        }
    }
}