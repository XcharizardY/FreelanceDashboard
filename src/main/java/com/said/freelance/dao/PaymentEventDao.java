package com.said.freelance.dao;

import com.said.freelance.model.PaymentEvent;
import com.said.freelance.util.Money;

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
 * status transition. This is the one place PaymentEmailPoller (real IMAP
 * receipts), PaymentWebhookSandbox (local QA traffic), and the manual
 * "Mark Paid" action all go through, so the "how does a payment event
 * actually update an invoice" logic only exists once.
 */
public class PaymentEventDao {

    /**
     * Raw receipt text is debugging evidence only. Capping it at the DAO
     * boundary means a malformed/oversized email or QA payload cannot bloat
     * the database even when raw storage is explicitly enabled.
     */
    private static final int MAX_RAW_RECEIPT_CHARS = 2_000;

    public record RecordResult(boolean inserted, boolean invoiceMatched, PaymentEvent event) {}

    /**
     * Looks up the invoice this event claims to be for, decides MATCHED /
     * PARTIAL / UNMATCHED / REJECTED, inserts the ledger row, and - only when
     * the invoice's remaining balance is fully covered - flips it to Paid.
     *
     * Classification is cumulative: prior MATCHED/PARTIAL events for the same
     * invoice reduce the balance, so a partial payment followed by the
     * remainder correctly completes the invoice instead of staying PARTIAL
     * forever. A payment against an already-paid invoice is REJECTED rather
     * than being recorded as a second full payment.
     *
     * Returns inserted=false (and does nothing else) if this exact
     * message_id was already recorded, so callers (poller / sandbox) can
     * safely call this once per candidate without their own dedup logic.
     */
    public RecordResult recordEvent(String invoiceNumber, double amount, String currency,
                                     String source, String messageId, String rawReceipt) {
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Optional<InvoiceLookup> invoice = findInvoice(conn, invoiceNumber);

                String status;
                if (invoice.isEmpty()) {
                    status = "UNMATCHED";
                } else if (amount <= 0 || !Double.isFinite(amount) || amount > Money.MAX_AMOUNT) {
                    status = "REJECTED";
                } else if (!"USD".equalsIgnoreCase(currency)) {
                    // Invoices have no currency column and are denominated in
                    // USD. A EUR/GBP receipt cannot settle a USD balance
                    // without an exchange rate, so keep it in the ledger for
                    // manual review instead of marking the invoice paid.
                    status = "UNMATCHED";
                } else {
                    double remaining = invoice.get().amount() - invoice.get().alreadyPaid();
                    if (remaining <= 0.01) {
                        // The invoice is already fully covered by prior events.
                        status = "REJECTED";
                    } else if (amount > remaining + 0.01) {
                        // Never let an overstated payment silently mark an
                        // invoice paid - that's exactly the kind of malformed/
                        // adversarial input the QA sandbox exists to exercise.
                        status = "REJECTED";
                    } else if (amount < remaining - 0.01) {
                        status = "PARTIAL";
                    } else {
                        status = "MATCHED";
                    }
                }

                PaymentEvent event = new PaymentEvent(invoiceNumber, amount, currency, source, status, messageId, rawReceipt);
                Integer matchedInvoiceId = invoice.map(InvoiceLookup::id).orElse(null);
                boolean inserted = insert(conn, event, matchedInvoiceId);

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

    private record InvoiceLookup(int id, double amount, double alreadyPaid) {}

    private Optional<InvoiceLookup> findInvoice(Connection conn, String invoiceNumber) throws SQLException {
        // Sum by invoice_id, which is the immutable identity of the invoice
        // this event was reconciled against. The invoice_number fallback is
        // only for legacy rows written before invoice_id existed. Summing by
        // number alone would let a recycled number inherit old payments.
        String sql = "SELECT i.id, i.amount, " +
                     "COALESCE((SELECT SUM(COALESCE(pe.amount, 0)) FROM payment_events pe " +
                     "          WHERE pe.status IN ('MATCHED', 'PARTIAL') " +
                     "          AND upper(pe.currency) = 'USD' " +
                     "          AND (pe.invoice_id = i.id OR (pe.invoice_id IS NULL " +
                     "               AND pe.invoice_number = i.invoice_number COLLATE NOCASE " +
                     "               AND date(pe.processed_at) >= i.issue_date))), 0) AS already_paid " +
                     "FROM invoices i WHERE i.invoice_number = ? COLLATE NOCASE " +
                     "ORDER BY i.id LIMIT 1";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, invoiceNumber);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new InvoiceLookup(
                        rs.getInt("id"), rs.getDouble("amount"), rs.getDouble("already_paid")));
                }
                return Optional.empty();
            }
        }
    }

    /**
     * Records an explicit "Mark Paid" click as a real ledger entry, so the
     * balance is covered exactly once even if a matching email arrives later.
     * Returns false when the invoice is missing or already paid.
     */
    public boolean recordManualPayment(int invoiceId) {
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String invoiceNumber;
                try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT invoice_number FROM invoices WHERE id = ? AND status != 'Paid'")) {
                    stmt.setInt(1, invoiceId);
                    try (ResultSet rs = stmt.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            return false;
                        }
                        invoiceNumber = rs.getString("invoice_number");
                    }
                }

                // Record only the remaining balance. If a PARTIAL payment is
                // already in the ledger, writing the full invoice amount would
                // overstate collected revenue.
                Optional<InvoiceLookup> lookup = findInvoice(conn, invoiceNumber);
                if (lookup.isEmpty() || lookup.get().id() != invoiceId) {
                    conn.rollback();
                    return false;
                }
                double amount = com.said.freelance.util.Money.round(
                    lookup.get().amount() - lookup.get().alreadyPaid());
                if (amount <= 0) {
                    conn.rollback();
                    return false;
                }

                try (PreparedStatement stmt = conn.prepareStatement(
                    "INSERT INTO payment_events " +
                    "(invoice_number, amount, currency, source, status, message_id, invoice_id) " +
                    "VALUES (?, ?, 'USD', 'MANUAL', 'MATCHED', ?, ?)")) {
                    stmt.setString(1, invoiceNumber);
                    stmt.setDouble(2, amount);
                    stmt.setString(3, "manual:" + invoiceId + ":" + java.util.UUID.randomUUID());
                    stmt.setInt(4, invoiceId);
                    stmt.executeUpdate();
                }
                try (PreparedStatement stmt = conn.prepareStatement(
                    "UPDATE invoices SET status = 'Paid' WHERE id = ? AND status != 'Paid'")) {
                    stmt.setInt(1, invoiceId);
                    stmt.executeUpdate();
                }

                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            System.err.println("PaymentEventDao.recordManualPayment: " + e.getMessage());
            return false;
        }
    }

    /** Returns false (instead of throwing) when message_id already exists - that's the expected dedup path. */
    private boolean insert(Connection conn, PaymentEvent event, Integer invoiceId) throws SQLException {
        String sql = "INSERT INTO payment_events " +
                     "(invoice_number, amount, currency, source, status, message_id, raw_receipt, invoice_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, event.getInvoiceNumber());
            if (Double.isFinite(event.getAmount())) {
                stmt.setDouble(2, event.getAmount());
            } else {
                // Keep the rejected event for audit, but SQLite cannot store
                // NaN/Infinity as a REAL value.
                stmt.setNull(2, java.sql.Types.REAL);
            }
            stmt.setString(3, event.getCurrency());
            stmt.setString(4, event.getSource());
            stmt.setString(5, event.getStatus());
            stmt.setString(6, event.getMessageId());
            stmt.setString(7, limitedRawReceipt(event.getRawReceipt()));
            if (invoiceId == null) {
                stmt.setNull(8, java.sql.Types.INTEGER);
            } else {
                stmt.setInt(8, invoiceId);
            }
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

    private static String limitedRawReceipt(String rawReceipt) {
        if (rawReceipt == null) return null;
        if (rawReceipt.length() <= MAX_RAW_RECEIPT_CHARS) return rawReceipt;
        return rawReceipt.substring(0, MAX_RAW_RECEIPT_CHARS) + "\n…[truncated]";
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
                        rs.getString("currency"),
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
