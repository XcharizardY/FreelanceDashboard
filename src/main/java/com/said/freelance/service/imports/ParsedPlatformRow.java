package com.said.freelance.service.imports;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;

/**
 * A normalized row produced by a platform CSV parser. Keeping this separate
 * from the database model makes the parsing/classification rules testable
 * without a database.
 */
public record ParsedPlatformRow(
    Platform platform,
    String externalId,
    PlatformIncome.EntryType entryType,
    String occurredOn,
    String description,
    String clientName,
    String contractRef,
    Double grossAmount,
    Double feeAmount,
    double netAmount,
    String currency,
    String sourceFile,
    String rawRow,
    boolean selectedByDefault,
    String warning) {

    public boolean isImportable() {
        return selectedByDefault
            && entryType == PlatformIncome.EntryType.EARNING
            && netAmount > 0
            && "USD".equalsIgnoreCase(currency);
    }
}
