package com.said.freelance.dao;

import com.said.freelance.model.TimeEntry;
import com.said.freelance.util.Money;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Owns invoice numbering, creation, deletion, and the "which unbilled entries
 * belong on this invoice" query. Keeping this out of the controller makes the
 * financial rules testable and keeps the UI thread's code small.
 */
public class InvoiceDao {

    public record CreatedInvoice(int id, String invoiceNumber) {}

    public CreatedInvoice createInvoice(int clientId, double amount, String issueDate, String status,
                                        List<Integer> timeEntryIds) throws SQLException {
        if (!Double.isFinite(amount) || amount <= 0) {
            throw new IllegalArgumentException("Invoice amount must be a positive number.");
        }
        String normalizedStatus = "Sent".equalsIgnoreCase(status) ? "Sent" : "Draft";

        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String invoiceNumber = nextInvoiceNumber(conn);
                int invoiceId;

                try (PreparedStatement stmt = conn.prepareStatement(
                    "INSERT INTO invoices (invoice_number, client_id, amount, issue_date, status) " +
                    "VALUES (?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                    stmt.setString(1, invoiceNumber);
                    stmt.setInt(2, clientId);
                    stmt.setDouble(3, Money.round(amount));
                    stmt.setString(4, issueDate);
                    stmt.setString(5, normalizedStatus);
                    stmt.executeUpdate();
                    try (ResultSet keys = stmt.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("The database did not return the new invoice id.");
                        }
                        invoiceId = keys.getInt(1);
                    }
                }

                markEntriesBilled(conn, clientId, invoiceId, timeEntryIds);
                conn.commit();
                return new CreatedInvoice(invoiceId, invoiceNumber);
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    /**
     * Allocates the next invoice number for the current year. The caller must
     * already be in a transaction: the UPDATE takes SQLite's write lock and the
     * following SELECT reads the incremented value before anyone else can.
     * Numbers are never reused, even after the invoice is deleted.
     */
    public String nextInvoiceNumber(Connection conn) throws SQLException {
        int year = LocalDate.now().getYear();

        try (PreparedStatement ensure = conn.prepareStatement(
            "INSERT OR IGNORE INTO invoice_sequences(year, last_seq) VALUES(?, 0)")) {
            ensure.setInt(1, year);
            ensure.executeUpdate();
        }
        try (PreparedStatement update = conn.prepareStatement(
            "UPDATE invoice_sequences SET last_seq = last_seq + 1 WHERE year = ?")) {
            update.setInt(1, year);
            update.executeUpdate();
        }

        int sequence;
        try (PreparedStatement select = conn.prepareStatement(
            "SELECT last_seq FROM invoice_sequences WHERE year = ?")) {
            select.setInt(1, year);
            try (ResultSet rs = select.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Could not allocate an invoice number.");
                }
                sequence = rs.getInt(1);
            }
        }
        return "INV-" + year + "-" + String.format(Locale.US, "%03d", sequence);
    }

    /**
     * Attaches exactly the selected entries to the invoice. The WHERE clause
     * re-checks that they are still unbilled and belong to the invoice's
     * client, so a stale dialog can never bill another client's time.
     *
     * <p>The returned count is checked by {@link #createInvoice}; if the
     * database skipped any selected row (already billed, deleted, or moved to
     * another client), the caller must roll back rather than save an invoice
     * whose amount no longer matches the hours attached to it.</p>
     */
    public int markEntriesBilled(Connection conn, int clientId, int invoiceId, List<Integer> timeEntryIds)
            throws SQLException {
        if (timeEntryIds == null || timeEntryIds.isEmpty()) return 0;

        List<Integer> uniqueIds = new ArrayList<>(new LinkedHashSet<>(timeEntryIds));
        for (Integer id : uniqueIds) {
            if (id == null) throw new SQLException("A selected time entry id was null.");
        }

        String placeholders = String.join(",", Collections.nCopies(uniqueIds.size(), "?"));
        String sql = "UPDATE time_entries SET invoice_id = ?, billed_at = CURRENT_TIMESTAMP " +
                     "WHERE id IN (" + placeholders + ") " +
                     "AND invoice_id IS NULL AND billed_at IS NULL " +
                     "AND project_id IN (SELECT id FROM projects WHERE client_id = ?)";
        int updated;
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            int index = 1;
            stmt.setInt(index++, invoiceId);
            for (Integer id : uniqueIds) {
                stmt.setInt(index++, id);
            }
            stmt.setInt(index, clientId);
            updated = stmt.executeUpdate();
        }

        if (updated != uniqueIds.size()) {
            throw new SQLException("Only " + updated + " of " + uniqueIds.size() +
                " selected time entries could be attached. They may already be billed or belong " +
                "to another client. No invoice was created.");
        }
        return updated;
    }

    /** Entries with neither an invoice nor a billed-at marker, newest last. */
    public List<TimeEntry> getUnbilledEntries(int clientId) throws SQLException {
        List<TimeEntry> entries = new ArrayList<>();
        String sql = "SELECT t.*, p.name AS project_name FROM time_entries t " +
                     "JOIN projects p ON t.project_id = p.id " +
                     "WHERE p.client_id = ? AND t.invoice_id IS NULL AND t.billed_at IS NULL " +
                     "ORDER BY t.created_at";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, clientId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    TimeEntry entry = new TimeEntry(
                        rs.getInt("id"), rs.getInt("project_id"), rs.getString("task_description"),
                        rs.getDouble("duration_hours"), rs.getString("created_at"));
                    entry.setProjectName(rs.getString("project_name"));
                    entries.add(entry);
                }
            }
        }
        return entries;
    }

    /**
     * Deletion is only allowed when no payment has been recorded. An invoice
     * with any MATCHED/PARTIAL payment is a financial record and is refused.
     * Draft/Sent invoices with no payments release their hours back to the
     * unbilled pool; if a paid invoice is ever removed by another path,
     * billed_at deliberately survives so the hours cannot be re-billed.
     */
    public void deleteInvoice(int invoiceId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String status = null;
                try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT status FROM invoices WHERE id = ?")) {
                    stmt.setInt(1, invoiceId);
                    try (ResultSet rs = stmt.executeQuery()) {
                        if (rs.next()) status = rs.getString(1);
                    }
                }
                if (status == null) {
                    conn.rollback();
                    return;
                }

                try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT COUNT(*) FROM payment_events pe JOIN invoices i ON i.id = ? " +
                    "WHERE pe.status IN ('MATCHED', 'PARTIAL') AND (pe.invoice_id = i.id OR " +
                    "  (pe.invoice_id IS NULL AND pe.invoice_number = i.invoice_number COLLATE NOCASE " +
                    "   AND date(pe.processed_at) >= i.issue_date))")) {
                    stmt.setInt(1, invoiceId);
                    try (ResultSet rs = stmt.executeQuery()) {
                        if (rs.next() && rs.getInt(1) > 0) {
                            throw new SQLException("This invoice has recorded payments and cannot be deleted.");
                        }
                    }
                }

                if (!"Paid".equalsIgnoreCase(status)) {
                    try (PreparedStatement stmt = conn.prepareStatement(
                        "UPDATE time_entries SET invoice_id = NULL, billed_at = NULL WHERE invoice_id = ?")) {
                        stmt.setInt(1, invoiceId);
                        stmt.executeUpdate();
                    }
                }

                try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM invoices WHERE id = ?")) {
                    stmt.setInt(1, invoiceId);
                    stmt.executeUpdate();
                }
                conn.commit();
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }
}
