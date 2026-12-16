package com.said.freelance.service.imports;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Shared CSV-to-ledger pipeline. Subclasses only supply their header aliases
 * and the platform-specific transaction classification; date, money,
 * duplicate-id, and default-selection rules stay consistent.
 */
abstract class AbstractPlatformCsvParser implements PlatformCsvParser {

    protected abstract CsvProfile profile();

    protected abstract PlatformIncome.EntryType classify(String type, String description,
                                                         String status, double amount);

    protected boolean isPending(String status, String description) {
        return PlatformCsvSupport.looksPending(status, description);
    }

    @Override
    public ParseResult parse(CsvDocument document, String sourceFile) throws CsvFormatException {
        CsvProfile profile = profile();
        int dateIndex = PlatformCsvSupport.require(document, "date", profile.date());
        int amountIndex = PlatformCsvSupport.optional(document, profile.amount());
        int netIndex = PlatformCsvSupport.optional(document, profile.net());
        if (amountIndex < 0 && netIndex < 0) {
            throw new CsvFormatException(
                "This CSV is missing an amount/earnings column. Detected headers: " +
                    String.join(", ", document.headers()),
                document.headers(), List.of("amount"));
        }
        if (amountIndex < 0) {
            amountIndex = netIndex;
            netIndex = -1;
        }

        int feeIndex = PlatformCsvSupport.optional(document, profile.fee());
        int typeIndex = PlatformCsvSupport.optional(document, profile.type());
        int descriptionIndex = PlatformCsvSupport.optional(document, profile.description());
        int clientIndex = PlatformCsvSupport.optional(document, profile.client());
        int contractIndex = PlatformCsvSupport.optional(document, profile.contract());
        int currencyIndex = PlatformCsvSupport.optional(document, profile.currency());
        int externalIdIndex = PlatformCsvSupport.optional(document, profile.externalId());
        int statusIndex = PlatformCsvSupport.optional(document, profile.status());

        List<ParsedPlatformRow> rows = new ArrayList<>();
        List<String> warnings = new ArrayList<>(document.warnings());
        // Two genuinely separate rows can be identical in every column when
        // the export has no transaction id. The first keeps the plain hash so
        // previously staged rows do not duplicate; later occurrences get a
        // stable ordinal suffix so they stage as separate ledger entries.
        Map<String, Integer> hashOccurrences = new HashMap<>();
        int rowNumber = 1;

        for (List<String> row : document.rows()) {
            rowNumber++;
            String dateRaw = document.value(row, dateIndex);
            Optional<LocalDate> date = PlatformCsvSupport.date(dateRaw);
            if (date.isEmpty()) {
                warnings.add("Row " + rowNumber + ": could not read date \"" + dateRaw + "\"; skipped.");
                continue;
            }

            String amountRaw = document.value(row, amountIndex);
            OptionalDouble amount = PlatformCsvSupport.money(amountRaw);
            OptionalDouble fee = feeIndex >= 0
                ? PlatformCsvSupport.money(document.value(row, feeIndex))
                : OptionalDouble.empty();
            OptionalDouble net = netIndex >= 0
                ? PlatformCsvSupport.money(document.value(row, netIndex))
                : OptionalDouble.empty();

            // Some exports leave the gross cell blank on fee-adjusted rows;
            // net + fee is still enough to reconstruct the gross amount.
            if (amount.isEmpty() && net.isPresent()) {
                double gross = net.getAsDouble()
                    + (fee.isPresent() ? Math.abs(fee.getAsDouble()) : 0);
                amount = OptionalDouble.of(gross);
            }
            if (amount.isEmpty()) {
                warnings.add("Row " + rowNumber + ": could not read amount \"" + amountRaw + "\"; skipped.");
                continue;
            }

            Amounts amounts = amounts(amount.getAsDouble(), fee, net);
            String typeText = typeIndex >= 0 ? document.value(row, typeIndex) : "";
            String description = descriptionIndex >= 0 ? document.value(row, descriptionIndex)
                : PlatformCsvSupport.nullable(typeText);
            String status = statusIndex >= 0 ? document.value(row, statusIndex) : "";
            String currency = currencyIndex >= 0
                ? PlatformCsvSupport.currency(document.value(row, currencyIndex))
                : "USD";
            String client = clientIndex >= 0
                ? PlatformCsvSupport.nullable(document.value(row, clientIndex))
                : null;
            String contract = contractIndex >= 0
                ? PlatformCsvSupport.nullable(document.value(row, contractIndex))
                : null;

            PlatformIncome.EntryType entryType = classify(typeText, description, status, amounts.net());
            boolean pending = isPending(status, description);
            boolean cancelled = PlatformCsvSupport.looksCancelled(status)
                || PlatformCsvSupport.looksCancelled(typeText)
                || PlatformCsvSupport.looksCancelled(description);
            boolean selected = entryType == PlatformIncome.EntryType.EARNING
                && amounts.net() > 0
                && "USD".equalsIgnoreCase(currency)
                && !pending
                && !cancelled
                && PlatformCsvSupport.looksCompleted(status);

            String suppliedId = externalIdIndex >= 0 ? document.value(row, externalIdIndex) : "";
            String externalId = PlatformCsvSupport.externalId(
                platform(), suppliedId, date.get(), description, client, amounts.net(), currency);
            if (PlatformCsvSupport.clean(suppliedId).isEmpty()) {
                int occurrence = hashOccurrences.merge(externalId, 1, Integer::sum);
                if (occurrence > 1) externalId = externalId + "#" + occurrence;
            }

            List<String> reasons = new ArrayList<>();
            switch (entryType) {
                case WITHDRAWAL -> reasons.add("Withdrawal — not income; leave unchecked.");
                case FEE -> reasons.add("Platform fee — not income.");
                case REFUND -> reasons.add("Refund/chargeback — review before importing.");
                case OTHER -> reasons.add("Unrecognized transaction type — review before importing.");
                default -> { }
            }
            if (pending) reasons.add("Pending clearance — not counted yet.");
            if (cancelled) reasons.add("Cancelled/refunded status — not counted as income.");
            if (entryType == PlatformIncome.EntryType.EARNING && amounts.net() <= 0) {
                reasons.add("Non-positive earning; leave unchecked.");
            }
            if (!"USD".equalsIgnoreCase(currency)) {
                reasons.add("Currency " + currency + " — excluded from USD totals.");
            } else if (entryType == PlatformIncome.EntryType.EARNING && !pending
                    && !cancelled && !PlatformCsvSupport.looksCompleted(status)) {
                reasons.add("Status \"" + status + "\" is not completed — not counted yet.");
            }

            String raw = PlatformCsvSupport.rawRow(row);
            rows.add(new ParsedPlatformRow(
                platform(),
                externalId,
                entryType,
                date.get().toString(),
                description,
                client,
                contract,
                amounts.gross(),
                amounts.fee(),
                amounts.net(),
                currency,
                sourceFile,
                raw,
                selected,
                String.join(" ", reasons)));
        }

        return new ParseResult(rows, warnings);
    }

    /**
     * Net amount is the value that matters for revenue. Use an explicit net
     * column when present; otherwise subtract an explicit fee column; if the
     * export only has one amount column, treat it as net (which is what
     * Upwork's transaction history does).
     */
    private Amounts amounts(double amount, OptionalDouble fee, OptionalDouble net) {
        if (amount < 0) {
            // Withdrawals/refunds are stored signed for audit but never
            // counted as income, so applying a fee subtraction would only
            // obscure the original transaction.
            return new Amounts(amount, fee.isPresent() ? Math.abs(fee.getAsDouble()) : null, amount);
        }
        if (net.isPresent()) {
            double netValue = net.getAsDouble();
            Double feeValue = fee.isPresent()
                ? Math.abs(fee.getAsDouble())
                : (amount >= netValue ? amount - netValue : null);
            return new Amounts(amount, feeValue, netValue);
        }
        if (fee.isPresent()) {
            double feeValue = Math.abs(fee.getAsDouble());
            return new Amounts(amount, feeValue, amount - feeValue);
        }
        return new Amounts(amount, 0.0, amount);
    }

    private record Amounts(Double gross, Double fee, double net) {}
}
