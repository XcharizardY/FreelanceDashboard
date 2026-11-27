package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
import com.said.freelance.config.FreelanceSettings;
import com.said.freelance.model.TimeEntry;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

public class HomeController {

    @FXML private Label revenueLabel;
    @FXML private Label activeProjectsLabel;
    @FXML private Label hoursTrackedLabel;
    @FXML private Label pipelineValueLabel;
    @FXML private Label pipelineRateLabel;

    @FXML private BarChart<String, Number> revenueChart;
    
    @FXML private TableView<TimeEntry> recentActivityTable;
    @FXML private TableColumn<TimeEntry, String> projectCol;
    @FXML private TableColumn<TimeEntry, String> hoursCol;
    @FXML private TableColumn<TimeEntry, String> dateCol;

    private ObservableList<TimeEntry> recentEntries = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        // Defensive Null Checks to prevent UI Load Crashes
        if (projectCol != null) projectCol.setCellValueFactory(new PropertyValueFactory<>("projectName"));
        if (hoursCol != null) hoursCol.setCellValueFactory(new PropertyValueFactory<>("durationFormatted"));
        if (dateCol != null) dateCol.setCellValueFactory(new PropertyValueFactory<>("dateFormatted"));

        if (recentActivityTable != null) {
            recentActivityTable.setPlaceholder(new Label("No activity yet — log time from the Time Tracker to see it here."));
        }

        loadMetrics();
        loadChartData();
        loadRecentActivity();
    }

    private void loadMetrics() {
        double totalRevenue = 0.0;
        int activeProjects = 0;
        double totalHours = 0.0;
        double unrealizedPipeline = 0.0;
        double hourlyRate = FreelanceSettings.standardHourlyRate();

        try (Connection conn = DatabaseConnection.getConnection()) {
            try (var stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(
                     "SELECT SUM(amount) FROM invoices WHERE status = 'Paid' " +
                     "AND strftime('%Y-%m', issue_date) = strftime('%Y-%m', 'now')")) {
                if (rs.next()) totalRevenue = rs.getDouble(1);
            }
            try (var stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT COUNT(id) FROM projects WHERE status = 'Active'")) {
                if (rs.next()) activeProjects = rs.getInt(1);
            }
            try (var stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT SUM(duration_hours) FROM time_entries")) {
                if (rs.next()) totalHours = rs.getDouble(1);
            }
            unrealizedPipeline = calculateUnrealizedPipeline(conn, hourlyRate);
        } catch (SQLException e) {
            System.err.println("SQL Exception in loadMetrics(): " + e.getMessage());
        }

        if (revenueLabel != null) revenueLabel.setText(String.format("$%,.2f", totalRevenue));
        if (activeProjectsLabel != null) activeProjectsLabel.setText(String.valueOf(activeProjects));
        if (hoursTrackedLabel != null) hoursTrackedLabel.setText(String.format("%.1f", totalHours));
        if (pipelineValueLabel != null) pipelineValueLabel.setText(String.format("$%,.2f", unrealizedPipeline));
        if (pipelineRateLabel != null) pipelineRateLabel.setText(String.format("At $%,.2f/hr", hourlyRate));
    }

    /**
     * Forecasts only active projects with estimates. Invoice amounts are
     * allocated proportionally across the invoiced hours linked to each
     * project, avoiding double-counting a multi-project invoice.
     */
    private double calculateUnrealizedPipeline(Connection conn, double hourlyRate) throws SQLException {
        String sql = "SELECT COALESCE(SUM(CASE WHEN (p.estimated_hours * ?) - COALESCE(allocated.invoiced_amount, 0) > 0 " +
            "THEN (p.estimated_hours * ?) - COALESCE(allocated.invoiced_amount, 0) ELSE 0 END), 0) " +
            "FROM projects p LEFT JOIN (" +
            "SELECT t.project_id, SUM(i.amount * t.duration_hours / totals.total_hours) AS invoiced_amount " +
            "FROM time_entries t JOIN invoices i ON i.id = t.invoice_id " +
            "JOIN (SELECT invoice_id, SUM(duration_hours) AS total_hours FROM time_entries " +
            "WHERE invoice_id IS NOT NULL GROUP BY invoice_id) totals ON totals.invoice_id = t.invoice_id " +
            "GROUP BY t.project_id" +
            ") allocated ON allocated.project_id = p.id " +
            "WHERE p.status = 'Active' AND p.estimated_hours IS NOT NULL";
        try (var statement = conn.prepareStatement(sql)) {
            statement.setDouble(1, hourlyRate);
            statement.setDouble(2, hourlyRate);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getDouble(1) : 0.0;
            }
        }
    }

    private void loadChartData() {
        if (revenueChart == null) return; // Prevent crash if FXML is unlinked

        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("Revenue");

        // Take the six most recent months first, then flip the result back to
        // ascending order so the chart reads left-to-right. A plain
        // "ORDER BY month ASC LIMIT 6" would show the oldest six months.
        String query = "SELECT month, total FROM (" +
                       "  SELECT strftime('%Y-%m', issue_date) AS month, COALESCE(SUM(amount), 0) AS total " +
                       "  FROM invoices WHERE status = 'Paid' AND issue_date IS NOT NULL " +
                       "  GROUP BY month ORDER BY month DESC LIMIT 6" +
                       ") ORDER BY month ASC";

        try (Connection conn = DatabaseConnection.getConnection();
             var statement = conn.createStatement();
             ResultSet rs = statement.executeQuery(query)) {
            while (rs.next()) {
                String month = rs.getString("month");
                double total = rs.getDouble("total");
                if (month != null) series.getData().add(new XYChart.Data<>(month, total));
            }
        } catch (SQLException e) {
            System.err.println("SQL Exception in loadChartData(): " + e.getMessage());
        }

        revenueChart.getData().clear();
        revenueChart.getData().add(series);
        revenueChart.setLegendVisible(false);
    }

    private void loadRecentActivity() {
        if (recentActivityTable == null) return; // Prevent crash if FXML is unlinked
        recentEntries.clear();

        String query = "SELECT t.*, p.name as project_name FROM time_entries t " +
                       "LEFT JOIN projects p ON t.project_id = p.id " +
                       "ORDER BY t.created_at DESC LIMIT 5";

        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery(query)) {
            while (rs.next()) {
                TimeEntry entry = new TimeEntry(
                    rs.getInt("id"), rs.getInt("project_id"), rs.getString("task_description"),
                    rs.getDouble("duration_hours"), rs.getString("created_at")
                );
                entry.setProjectName(rs.getString("project_name"));
                recentEntries.add(entry);
            }
            recentActivityTable.setItems(recentEntries);
        } catch (SQLException e) {
            System.err.println("SQL Exception in loadRecentActivity(): " + e.getMessage());
        }
    }
}
