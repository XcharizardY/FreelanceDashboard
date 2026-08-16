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

    @FXML private Label revenueLabel;
    @FXML private Label activeProjectsLabel;
    @FXML private Label hoursTrackedLabel;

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

        try (Connection conn = DatabaseConnection.getConnection()) {
            try (ResultSet rs = conn.createStatement().executeQuery(
                "SELECT SUM(amount) FROM invoices WHERE status = 'Paid' " +
                "AND strftime('%Y-%m', issue_date) = strftime('%Y-%m', 'now')")) {
                if (rs.next()) totalRevenue = rs.getDouble(1);
            }
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT COUNT(id) FROM projects WHERE status = 'Active'")) {
                if (rs.next()) activeProjects = rs.getInt(1);
            }
            try (ResultSet rs = conn.createStatement().executeQuery("SELECT SUM(duration_hours) FROM time_entries")) {
                if (rs.next()) totalHours = rs.getDouble(1);
            }
        } catch (SQLException e) {
            System.err.println("SQL Exception in loadMetrics()");
        }

        if (revenueLabel != null) revenueLabel.setText(String.format("$%,.2f", totalRevenue));
        if (activeProjectsLabel != null) activeProjectsLabel.setText(String.valueOf(activeProjects));
        if (hoursTrackedLabel != null) hoursTrackedLabel.setText(String.format("%.1f", totalHours));
    }

    private void loadChartData() {
        if (revenueChart == null) return; // Prevent crash if FXML is unlinked

        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("Revenue");

        String query = "SELECT strftime('%Y-%m', issue_date) as month, SUM(amount) as total " +
                       "FROM invoices WHERE status = 'Paid' GROUP BY month ORDER BY month ASC LIMIT 6";

        try (Connection conn = DatabaseConnection.getConnection();
             ResultSet rs = conn.createStatement().executeQuery(query)) {
            while (rs.next()) {
                String month = rs.getString("month");
                double total = rs.getDouble("total");
                if (month != null) series.getData().add(new XYChart.Data<>(month, total));
            }
        } catch (SQLException e) {
            System.err.println("SQL Exception in loadChartData()");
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
            System.err.println("SQL Exception in loadRecentActivity()");
        }
    }
}