package com.said.freelance.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Combined revenue reads. Direct-client invoice payments live in
 * payment_events; marketplace earnings live in platform_income. Keeping the
 * union here means the dashboard, chart, and tests all agree on what counts
 * as revenue.
 *
 * <p>Amounts are reported per-currency since Upwork/Fiverr can pay in non-USD
 * currencies. The UI decides how to display the breakdown (separate totals,
 * converted with a live rate, etc.).</p>
 */
public class RevenueDao {

    public record MonthTotal(String month, Map<String, Double> totalsByCurrency) {}

    private static final String PAYMENT_STATUSES = "('MATCHED', 'PARTIAL')";

    public Map<String, Double> currentMonthTotalsByCurrency() throws SQLException {
        Map<String, Double> totals = new LinkedHashMap<>();

        // Direct invoice payments
        String sqlPayments = "SELECT currency, COALESCE(SUM(amount), 0) FROM payment_events " +
            "WHERE status IN " + PAYMENT_STATUSES + " " +
            "AND strftime('%Y-%m', processed_at, 'localtime') = " +
            "    strftime('%Y-%m', 'now', 'localtime') " +
            "GROUP BY currency";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sqlPayments);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                totals.put(rs.getString("currency"), rs.getDouble(2));
            }
        }

        // Platform earnings (already filtered to EARNING + net_amount > 0)
        String sqlPlatform = "SELECT currency, COALESCE(SUM(net_amount), 0) FROM platform_income " +
            "WHERE status = 'IMPORTED' AND entry_type = 'EARNING' AND net_amount > 0 " +
            "AND strftime('%Y-%m', occurred_on) = strftime('%Y-%m', 'now', 'localtime') " +
            "GROUP BY currency";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sqlPlatform);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                String currency = rs.getString("currency");
                totals.merge(currency, rs.getDouble(2), Double::sum);
            }
        }

        return totals;
    }

    /**
     * Total for the current month in the primary currency (USD). Used by
     * existing UI code that expects a single number.
     */
    public double currentMonthTotal() throws SQLException {
        return currentMonthTotalsByCurrency().getOrDefault("USD", 0.0);
    }

    public double currentMonthInvoiceTotal() throws SQLException {
        String sql = "SELECT COALESCE(SUM(amount), 0) FROM payment_events " +
            "WHERE status IN " + PAYMENT_STATUSES + " " +
            "AND upper(currency) = 'USD' " +
            "AND strftime('%Y-%m', processed_at, 'localtime') = " +
            "    strftime('%Y-%m', 'now', 'localtime')";
        return queryDouble(sql);
    }

    public double currentMonthPlatformTotal() throws SQLException {
        String sql = "SELECT COALESCE(SUM(net_amount), 0) FROM platform_income " +
            "WHERE status = 'IMPORTED' AND entry_type = 'EARNING' AND net_amount > 0 " +
            "AND upper(currency) = 'USD' " +
            "AND strftime('%Y-%m', occurred_on) = strftime('%Y-%m', 'now', 'localtime')";
        return queryDouble(sql);
    }

    public Map<String, Double> totalPlatformImportedNetByCurrency() throws SQLException {
        Map<String, Double> totals = new LinkedHashMap<>();
        String sql = "SELECT currency, COALESCE(SUM(net_amount), 0) FROM platform_income " +
            "WHERE status = 'IMPORTED' AND entry_type = 'EARNING' AND net_amount > 0 " +
            "GROUP BY currency";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                totals.put(rs.getString("currency"), rs.getDouble(2));
            }
        }
        return totals;
    }

    public double totalPlatformImportedNet() throws SQLException {
        return totalPlatformImportedNetByCurrency().getOrDefault("USD", 0.0);
    }

    /**
     * Returns the six most recent months in ascending order, with per-currency
     * totals for each month.
     */
    public List<MonthTotal> lastSixMonths() throws SQLException {
        String sql = "WITH combined AS (" +
            "  SELECT strftime('%Y-%m', processed_at, 'localtime') AS month, currency, amount AS total " +
            "  FROM payment_events WHERE status IN " + PAYMENT_STATUSES + " " +
            "    AND processed_at IS NOT NULL " +
            "  UNION ALL " +
            "  SELECT strftime('%Y-%m', occurred_on) AS month, currency, net_amount AS total " +
            "  FROM platform_income WHERE status = 'IMPORTED' AND entry_type = 'EARNING' " +
            "    AND net_amount > 0 AND occurred_on IS NOT NULL" +
            ") SELECT month, currency, SUM(total) AS total FROM combined " +
            "WHERE month IN (SELECT DISTINCT month FROM combined ORDER BY month DESC LIMIT 6) " +
            "GROUP BY month, currency ORDER BY month ASC, currency ASC";

        Map<String, Map<String, Double>> monthMap = new LinkedHashMap<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                String month = rs.getString("month");
                if (month == null) continue;
                monthMap.computeIfAbsent(month, k -> new LinkedHashMap<>())
                    .merge(rs.getString("currency"), rs.getDouble("total"), Double::sum);
            }
        }

        List<MonthTotal> months = new ArrayList<>();
        for (Map.Entry<String, Map<String, Double>> entry : monthMap.entrySet()) {
            months.add(new MonthTotal(entry.getKey(), entry.getValue()));
        }
        return months;
    }

    private double queryDouble(String sql) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            return rs.next() ? rs.getDouble(1) : 0.0;
        }
    }
}
