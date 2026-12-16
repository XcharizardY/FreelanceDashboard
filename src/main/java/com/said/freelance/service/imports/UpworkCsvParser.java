package com.said.freelance.service.imports;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;

import static com.said.freelance.service.imports.CsvProfile.aliases;

/** Parses Upwork's Transaction History CSV export. */
public class UpworkCsvParser extends AbstractPlatformCsvParser {

    private static final CsvProfile PROFILE = new CsvProfile(
        aliases("date", "transactiondate", "datepaid", "posteddate"),
        aliases("amount", "grossamount", "gross", "total", "totalamount", "earnings"),
        aliases("fee", "fees", "feeamount", "servicefee", "upworkfee", "platformfee"),
        aliases("netamount", "net", "amountafterfees"),
        aliases("type", "transactiontype", "category", "kind"),
        aliases("description", "details", "memo", "title", "note"),
        aliases("client", "clientname", "company", "buyer", "customer", "team"),
        aliases("contractid", "contract", "assignmentid", "jobid"),
        aliases("currency", "currencycode"),
        aliases("transactionid", "transaction", "id", "reference", "referenceid",
            "refid", "ref", "transactionreference"),
        aliases("status", "state", "paymentstatus")
    );

    @Override
    public Platform platform() {
        return Platform.UPWORK;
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
        // description ("Order cancelled" with no status column).
        if (PlatformCsvSupport.looksCancelled(status)
                || PlatformCsvSupport.looksCancelled(text)) {
            return PlatformIncome.EntryType.REFUND;
        }
        if (PlatformCsvSupport.containsAny(text, "withdraw", "transfer to bank", "payout")) {
            return PlatformIncome.EntryType.WITHDRAWAL;
        }
        if (PlatformCsvSupport.containsAny(text, "service fee", "membership", "connects",
                "platform fee", "processing fee")) {
            return PlatformIncome.EntryType.FEE;
        }
        if (PlatformCsvSupport.containsAny(text, "refund", "chargeback", "reversal")) {
            return PlatformIncome.EntryType.REFUND;
        }
        if (PlatformCsvSupport.containsAny(text, "adjustment", "correction")) {
            return PlatformIncome.EntryType.ADJUSTMENT;
        }
        if (PlatformCsvSupport.containsAny(text, "hourly", "fixed", "milestone", "bonus", "tip",
                "payment", "earning", "contract", "job")) {
            return PlatformIncome.EntryType.EARNING;
        }
        return PlatformIncome.EntryType.OTHER;
    }
}
