package com.said.freelance.model;

import com.said.freelance.util.Money;

/**
 * A single row from the payment_events ledger - one entry per payment
 * signal received, whether from the real IMAP poller or the local QA
 * sandbox. Deliberately never updated or deleted once inserted (see
 * schema.sql); it's the audit trail for "why did this invoice flip to
 * Paid", not a live/mutable record.
 */
public class PaymentEvent {
    private int id;
    private String invoiceNumber;
    private double amount;
    private String source;       // 'IMAP', 'QA_SANDBOX', or 'MANUAL'
    private String status;       // 'MATCHED', 'PARTIAL', 'UNMATCHED', 'REJECTED'
    private String messageId;    // email Message-ID, or a synthetic id for sandbox events
    private String rawReceipt;   // raw email body / raw JSON payload, kept for debugging
    private String processedAt;

    public PaymentEvent(String invoiceNumber, double amount, String source,
                         String status, String messageId, String rawReceipt) {
        this.invoiceNumber = invoiceNumber;
        this.amount = amount;
        this.source = source;
        this.status = status;
        this.messageId = messageId;
        this.rawReceipt = rawReceipt;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getInvoiceNumber() { return invoiceNumber; }
    public double getAmount() { return amount; }
    public String getSource() { return source; }
    public String getStatus() { return status; }
    public String getMessageId() { return messageId; }
    public String getRawReceipt() { return rawReceipt; }

    public String getProcessedAt() { return processedAt; }
    public void setProcessedAt(String processedAt) { this.processedAt = processedAt; }

    public String getAmountFormatted() {
        return Money.format(amount);
    }
}
