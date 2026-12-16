package com.said.freelance.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Combined revenue reads. Direct-client invoice payments live in
 * payment_events; marketplace earnings live in platform_income. Keeping the
 * union here means the dashboard, chart, and tests all agree on what counts
 * as revenue.
 */
public class RevenueDao {

    public record MonthTotal(String month, double total) {}

    private static final String PAYMENT_STATUSES = "('MATCHED', 'PARTIAL')";

    public double currentMonthInvoiceTotal() throws SQLException {
        String sql = "SELECT COALESCE(SUM(amount), 0) FROM payment_events " +
            "WHERE status IN " + PAYMENT_STATUSES + " " +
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

    public double currentMonthTotal() throws SQLException {
        return currentMonthInvoiceTotal() + currentMonthPlatformTotal();
    }

    public double totalPlatformImportedNet() throws SQLException {
        return queryDouble("SELECT COALESCE(SUM(net_amount), 0) FROM platform_income " +
            "WHERE status = 'IMPORTED' AND entry_type = 'EARNING' AND net_amount > 0 " +
            "AND upper(currency) = 'USD'");
    }

    /**
     * Returns the six most recent months in ascending order. A plain
     * "ORDER BY month ASC LIMIT 6" would show the oldest six months, so the
     * newest six are selected first and then reversed.
     */
    public List<MonthTotal> lastSixMonths() throws SQLException {
        String sql = "SELECT month, SUM(total) AS total FROM (" +
            "  SELECT strftime('%Y-%m', processed_at, 'localtime') AS month, amount AS total " +
            "  FROM payment_events WHERE status IN " + PAYMENT_STATUSES + " " +
            "    AND processed_at IS NOT NULL " +
            "  UNION ALL " +
            "  SELECT strftime('%Y-%m', occurred_on) AS month, net_amount AS total " +
            "  FROM platform_income WHERE status = 'IMPORTED' AND entry_type = 'EARNING' " +
            "    AND net_amount > 0 AND upper(currency) = 'USD' AND occurred_on IS NOT NULL" +
            ") GROUP BY month ORDER BY month DESC LIMIT 6";

        List<MonthTotal> months = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                String month = rs.getString("month");
                if (month != null) months.add(new MonthTotal(month, rs.getDouble("total")));
            }
        }
        Collections.reverse(months);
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
