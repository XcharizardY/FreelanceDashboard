package com.said.freelance.service.imports;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;

import static com.said.freelance.service.imports.CsvProfile.aliases;

/** Parses Fiverr's earnings/orders CSV export. */
public class FiverrCsvParser extends AbstractPlatformCsvParser {

    private static final CsvProfile PROFILE = new CsvProfile(
        aliases("date", "orderdate", "earningdate", "cleareddate", "transactiondate"),
        aliases("amount", "earnings", "gross", "total", "totalamount", "price", "orderamount"),
        aliases("fee", "fees", "feeamount", "servicefee", "fiverrfee", "platformfee", "commission"),
        aliases("netamount", "net", "amountafterfees", "clearedamount"),
        aliases("type", "transactiontype", "category", "kind"),
        aliases("description", "details", "memo", "title", "order", "note", "service",
            "gig", "gigtitle"),
        aliases("buyer", "client", "customer", "from", "username"),
        aliases("orderid", "order", "contractid", "contract", "jobid"),
        aliases("currency", "currencycode"),
        aliases("orderid", "order", "transactionid", "transaction", "id", "reference",
            "referenceid", "refid", "ref"),
        aliases("status", "state", "paymentstatus", "clearance")
    );

    @Override
    public Platform platform() {
        return Platform.FIVERR;
    }

    @Override
    protected CsvProfile profile() {
        return PROFILE;
    }

    @Override
    protected PlatformIncome.EntryType classify(String type, String description,
                                                String status, double amount) {
        String text = ((type == null ? "" : type) + " " + (description == null ? "" : description))
            .toLowerCase(java.util.Locale.ROOT);

        // Cancellation can be recorded in the status, the type, or the
        // description ("Order cancelled" with no status column). The shared
        // matcher covers both spellings (canceled/cancelled).
        if (PlatformCsvSupport.looksCancelled(status)
                || PlatformCsvSupport.looksCancelled(text)) {
            return PlatformIncome.EntryType.REFUND;
        }
        if (PlatformCsvSupport.containsAny(text, "withdraw", "payout", "transfer to bank")) {
            return PlatformIncome.EntryType.WITHDRAWAL;
        }
        if (PlatformCsvSupport.containsAny(text, "service fee", "fiverr fee", "platform fee",
                "processing fee", "commission")) {
            return PlatformIncome.EntryType.FEE;
        }
        if (PlatformCsvSupport.containsAny(text, "refund", "chargeback", "cancellation", "canceled")) {
            return PlatformIncome.EntryType.REFUND;
        }
        if (PlatformCsvSupport.containsAny(text, "adjustment", "correction")) {
            return PlatformIncome.EntryType.ADJUSTMENT;
        }
        if (PlatformCsvSupport.containsAny(text, "order", "earning", "sale", "tip", "completed",
                "cleared", "delivery")) {
            return PlatformIncome.EntryType.EARNING;
        }
        // Fiverr exports often have no "Type" column at all; a completed
        // order row is still an earning. A blank status stays unclassified;
        // statuses like "Unpaid" or "Incomplete" must not be treated as
        // completed via substring matching.
        if (!status.isBlank() && PlatformCsvSupport.looksCompleted(status)) {
            return PlatformIncome.EntryType.EARNING;
        }
        return PlatformIncome.EntryType.OTHER;
    }
}
