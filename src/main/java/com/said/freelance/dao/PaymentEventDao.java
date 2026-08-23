package com.said.freelance.dao;

import com.said.freelance.model.PaymentEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Owns all reads/writes against payment_events, plus the matching invoice
 * status transition. This is the one place both PaymentEmailPoller (real
 * IMAP receipts) and PaymentWebhookSandbox (local QA traffic) go through,
 * so the "how does a payment event actually update an invoice" logic only
 * exists once.
 */
public class PaymentEventDao {

    public record RecordResult(boolean inserted, boolean invoiceMatched, PaymentEvent event) {}

    /**
     * Looks up the invoice this event claims to be for, decides MATCHED /
     * PARTIAL / UNMATCHED / REJECTED, inserts the ledger row, and - only on
     * a full MATCHED amount - flips the invoice to Paid.
     *
     * Returns inserted=false (and does nothing else) if this exact
     * message_id was already recorded, so callers (poller / sandbox) can
     * safely call this once per candidate without their own dedup logic.
     */
    public RecordResult recordEvent(String invoiceNumber, double amount, String source,
                                     String messageId, String rawReceipt) {
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Optional<InvoiceLookup> invoice = findInvoice(conn, invoiceNumber);

                String status;
                if (invoice.isEmpty()) {
                    status = "UNMATCHED";
                } else if (amount <= 0) {
                    status = "REJECTED";
                } else if (amount > invoice.get().amount() + 0.01) {
                    // Never let an overstated payment silently mark an invoice
                    // paid - that's exactly the kind of malformed/adversarial
                    // input the QA sandbox exists to exercise.
                    status = "REJECTED";
                } else if (amount < invoice.get().amount() - 0.01) {
                    status = "PARTIAL";
                } else {
                    status = "MATCHED";
                }

                PaymentEvent event = new PaymentEvent(invoiceNumber, amount, source, status, messageId, rawReceipt);
                boolean inserted = insert(conn, event);

                boolean invoiceUpdated = false;
                if (inserted && "MATCHED".equals(status)) {
                    invoiceUpdated = markPaid(conn, invoice.get().id());
                }

                conn.commit();
                return new RecordResult(inserted, invoiceUpdated, event);
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            System.err.println("PaymentEventDao.recordEvent: " + e.getMessage());
            return new RecordResult(false, false, null);
        }
    }

    private record InvoiceLookup(int id, double amount) {}

    private Optional<InvoiceLookup> findInvoice(Connection conn, String invoiceNumber) throws SQLException {
        String sql = "SELECT id, amount FROM invoices WHERE invoice_number = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, invoiceNumber);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new InvoiceLookup(rs.getInt("id"), rs.getDouble("amount")));
                }
                return Optional.empty();
            }
        }
    }

    /** Returns false (instead of throwing) when message_id already exists - that's the expected dedup path. */
    private boolean insert(Connection conn, PaymentEvent event) throws SQLException {
        String sql = "INSERT INTO payment_events (invoice_number, amount, source, status, message_id, raw_receipt) " +
                     "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, event.getInvoiceNumber());
            stmt.setDouble(2, event.getAmount());
            stmt.setString(3, event.getSource());
            stmt.setString(4, event.getStatus());
            stmt.setString(5, event.getMessageId());
            stmt.setString(6, event.getRawReceipt());
            stmt.executeUpdate();
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (keys.next()) {
                    event.setId(keys.getInt(1));
                }
            }
            return true;
        } catch (SQLException e) {
            if (e.getMessage() != null && e.getMessage().contains("UNIQUE")) {
                return false; // Duplicate message_id - already processed on a prior poll.
            }
            throw e;
        }
    }

    private boolean markPaid(Connection conn, int invoiceId) throws SQLException {
        String sql = "UPDATE invoices SET status = 'Paid' WHERE id = ? AND status != 'Paid'";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, invoiceId);
            return stmt.executeUpdate() > 0;
        }
    }

    /** Most recent events first, for a future "payment activity" panel. */
    public List<PaymentEvent> getRecentEvents(int limit) {
        List<PaymentEvent> results = new ArrayList<>();
        String sql = "SELECT * FROM payment_events ORDER BY processed_at DESC LIMIT ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, limit);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    PaymentEvent event = new PaymentEvent(
                        rs.getString("invoice_number"),
                        rs.getDouble("amount"),
                        rs.getString("source"),
                        rs.getString("status"),
                        rs.getString("message_id"),
                        rs.getString("raw_receipt")
                    );
                    event.setId(rs.getInt("id"));
                    event.setProcessedAt(rs.getString("processed_at"));
                    results.add(event);
                }
            }
        } catch (SQLException e) {
            System.err.println("PaymentEventDao.getRecentEvents: " + e.getMessage());
        }
        return results;
    }
}
