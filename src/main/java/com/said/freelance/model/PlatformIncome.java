package com.said.freelance.model;

import com.said.freelance.util.Money;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * One row in the platform-income ledger. This is deliberately a separate
 * ledger from invoices: Upwork/Fiverr pay the freelancer after invoicing the
 * client themselves, so there is no local invoice to reconcile against.
 */
public class PlatformIncome {

    public enum EntryType {
        EARNING, FEE, WITHDRAWAL, REFUND, ADJUSTMENT, OTHER;

        public String dbValue() { return name(); }

        public static EntryType fromDb(String value) {
            if (value == null || value.isBlank()) return OTHER;
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return OTHER;
            }
        }

        public String label() {
            return switch (this) {
                case EARNING -> "Earning";
                case FEE -> "Fee";
                case WITHDRAWAL -> "Withdrawal";
                case REFUND -> "Refund";
                case ADJUSTMENT -> "Adjustment";
                case OTHER -> "Other";
            };
        }
    }

    public enum Status {
        PENDING, IMPORTED, IGNORED;

        public String dbValue() { return name(); }

        public static Status fromDb(String value) {
            if (value == null || value.isBlank()) return PENDING;
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return PENDING;
            }
        }

        public String label() {
            return switch (this) {
                case PENDING -> "Pending";
                case IMPORTED -> "Imported";
                case IGNORED -> "Ignored";
            };
        }
    }

    private static final DateTimeFormatter DISPLAY_DATE =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

    private final int id;
    private final Platform platform;
    private final String externalId;
    private final EntryType entryType;
    private final String occurredOn;
    private final String description;
    private final String clientName;
    private final String contractRef;
    private final Double grossAmount;
    private final Double feeAmount;
    private final double netAmount;
    private final String currency;
    private final Status status;
    private final Integer matchedClientId;
    private final Integer matchedProjectId;
    private final String matchedClientName;
    private final String matchedProjectName;
    private final String reviewNote;

    public PlatformIncome(int id, Platform platform, String externalId, EntryType entryType,
                          String occurredOn, String description, String clientName, String contractRef,
                          Double grossAmount, Double feeAmount, double netAmount, String currency,
                          Status status, Integer matchedClientId, Integer matchedProjectId,
                          String matchedClientName, String matchedProjectName, String reviewNote) {
        this.id = id;
        this.platform = platform;
        this.externalId = externalId;
        this.entryType = entryType == null ? EntryType.OTHER : entryType;
        this.occurredOn = occurredOn;
        this.description = description;
        this.clientName = clientName;
        this.contractRef = contractRef;
        this.grossAmount = grossAmount;
        this.feeAmount = feeAmount;
        this.netAmount = netAmount;
        this.currency = currency == null || currency.isBlank() ? "USD" : currency;
        this.status = status == null ? Status.PENDING : status;
        this.matchedClientId = matchedClientId;
        this.matchedProjectId = matchedProjectId;
        this.matchedClientName = matchedClientName;
        this.matchedProjectName = matchedProjectName;
        this.reviewNote = reviewNote;
    }

    public int getId() { return id; }
    public Platform getPlatform() { return platform; }
    public String getExternalId() { return externalId; }
    public EntryType getEntryType() { return entryType; }
    public String getOccurredOn() { return occurredOn; }
    public String getDescription() { return description; }
    public String getClientName() { return clientName; }
    public String getContractRef() { return contractRef; }
    public Double getGrossAmount() { return grossAmount; }
    public Double getFeeAmount() { return feeAmount; }
    public double getNetAmount() { return netAmount; }
    public String getCurrency() { return currency; }
    public Status getStatus() { return status; }
    public Integer getMatchedClientId() { return matchedClientId; }
    public Integer getMatchedProjectId() { return matchedProjectId; }
    public String getMatchedClientName() { return matchedClientName; }
    public String getMatchedProjectName() { return matchedProjectName; }
    public String getReviewNote() { return reviewNote; }

    public String getOccurredOnFormatted() {
        if (occurredOn == null) return "";
        try {
            return LocalDate.parse(occurredOn).format(DISPLAY_DATE);
        } catch (DateTimeParseException e) {
            return occurredOn;
        }
    }

    public String getEntryTypeLabel() { return entryType.label(); }
    public String getStatusLabel() { return status.label(); }
    public String getGrossFormatted() { return formatAmount(grossAmount); }
    public String getFeeFormatted() { return formatAmount(feeAmount); }
    public String getNetFormatted() { return formatAmount(netAmount); }

    /**
     * USD is the only currency in totals, but non-USD rows are still shown so
     * the user can review why they were excluded. Do not print a dollar sign
     * on a EUR/GBP row.
     */
    private String formatAmount(Double amount) {
        if (amount == null) return "—";
        if ("USD".equalsIgnoreCase(currency)) return Money.format(amount);
        return String.format(Locale.US, "%,.2f %s", Money.round(amount), currency);
    }

    public String getClientDisplay() {
        if (matchedClientName != null && !matchedClientName.isBlank()) return matchedClientName;
        if (clientName != null && !clientName.isBlank()) return clientName;
        return "—";
    }

    public String getDescriptionDisplay() {
        if (description != null && !description.isBlank()) return description;
        return "—";
    }

    /**
     * Only completed, positive, USD earnings are checked by default. A stored
     * review note (for example "Pending clearance") keeps a row out of the
     * default selection even when its type and amount look importable.
     */
    public boolean isImportable() {
        return status == Status.PENDING
            && entryType == EntryType.EARNING
            && netAmount > 0
            && "USD".equalsIgnoreCase(currency)
            && (reviewNote == null || reviewNote.isBlank());
    }

    public String warning() {
        if (reviewNote != null && !reviewNote.isBlank()) return reviewNote;
        if (entryType != EntryType.EARNING) {
            return entryType == EntryType.WITHDRAWAL
                ? "Withdrawal — not income; leave unchecked."
                : entryType.label() + " — not counted as earnings.";
        }
        if (netAmount <= 0) return "Non-positive earning; leave unchecked.";
        if (!"USD".equalsIgnoreCase(currency)) {
            return "Currency " + currency + " is not included in USD totals yet.";
        }
        return "";
    }
}
