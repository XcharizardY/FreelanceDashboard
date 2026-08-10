package com.said.freelance.ui;

import com.said.freelance.dao.DatabaseConnection;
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

    // --- Metric Cards ---
    @FXML private Label revenueLabel;
    @FXML private Label activeProjectsLabel;
    @FXML private Label hoursTrackedLabel;

    // --- Chart & Tables ---
    @FXML private BarChart<String, Number> revenueChart;
    
    @FXML private TableView<TimeEntry> recentActivityTable;
    @FXML private TableColumn<TimeEntry, String> projectCol;
    @FXML private TableColumn<TimeEntry, String> hoursCol;
    @FXML private TableColumn<TimeEntry, String> dateCol;

    private ObservableList<TimeEntry> recentEntries = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        // 1. Map Table Columns
        projectCol.setCellValueFactory(new PropertyValueFactory<>("projectName"));
        hoursCol.setCellValueFactory(new PropertyValueFactory<>("durationFormatted"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("dateFormatted"));

        // 2. Load Data from SQLite
        loadMetrics();
        loadChartData();
        loadRecentActivity();
    }

    private void loadMetrics() {
        double totalRevenue = 0.0;
        int activeProjects = 0;
        double totalHours = 0.0;

        try (Connection conn = DatabaseConnection.getConnection()) {
            
            // Query 1: Total Revenue (Only Paid Invoices)
            try (ResultSet rs = conn.createStatement().executeQuery(
                    "SELECT SUM(amount) FROM invoices WHERE status = 'Paid'")) {
                if (rs.next()) totalRevenue = rs.getDouble(1);
            }
            
            // Query 2: Count Active Projects
            try (ResultSet rs = conn.createStatement().executeQuery(
                    "SELECT COUNT(id) FROM projects WHERE status = 'Active'")) {
                if (rs.next()) activeProjects = rs.getInt(1);
            }
            
            // Query 3: Total Hours Logged
            try (ResultSet rs = conn.createStatement().executeQuery(
                    "SELECT SUM(duration_hours) FROM time_entries")) {
                if (rs.next()) totalHours = rs.getDouble(1);
            }
            
        } catch (SQLException e) {
            e.printStackTrace();
            System.err.println("Failed to load dashboard metrics.");
        }

        // Update UI Labels
        revenueLabel.setText(String.format("$%,.2f", totalRevenue));
        activeProjectsLabel.setText(String.valueOf(activeProjects));
        hoursTrackedLabel.setText(String.format("%.1f", totalHours));
    }

    private void loadChartData() {
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("Revenue");

        // Groups paid invoices by month using SQLite's strftime function
        String query = "SELECT strftime('%Y-%m', issue_date) as month, SUM(amount) as total " +
                       "FROM invoices WHERE status = 'Paid' " +
                       "GROUP BY month ORDER BY month ASC LIMIT 6";

        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery(query)) {

            while (rs.next()) {
                String month = rs.getString("month");
                double total = rs.getDouble("total");
                if (month != null) {
                    series.getData().add(new XYChart.Data<>(month, total));
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }

        revenueChart.getData().clear();
        revenueChart.getData().add(series);
        revenueChart.setLegendVisible(false); // Hides the legend since we only have one dataset
    }

    private void loadRecentActivity() {
        recentEntries.clear();
        // Fetch the 5 most recent time entries
        String query = "SELECT t.*, p.name as project_name FROM time_entries t " +
                       "LEFT JOIN projects p ON t.project_id = p.id " +
                       "ORDER BY t.created_at DESC LIMIT 5";

        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery(query)) {

            while (rs.next()) {
                TimeEntry entry = new TimeEntry(
                    rs.getInt("id"),
                    rs.getInt("project_id"),
                    rs.getString("task_description"),
                    rs.getDouble("duration_hours"),
                    rs.getString("created_at")
                );
                entry.setProjectName(rs.getString("project_name"));
                recentEntries.add(entry);
            }
            recentActivityTable.setItems(recentEntries);

        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
}