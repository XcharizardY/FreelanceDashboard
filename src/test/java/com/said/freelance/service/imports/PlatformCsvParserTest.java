package com.said.freelance.service.imports;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformCsvParserTest {

    @TempDir
    Path tempDir;

    @Test
    void upworkEarningsAreSelectedButFeesWithdrawalsRefundsAndPendingRowsAreNot() throws IOException {
        CsvDocument document = read("""
            Date,Type,Description,Client,Contract ID,Amount,Currency,Transaction ID,Status
            01/03/2026,Hourly,"Website, homepage",Acme,CTR-1,"$1,234.56",USD,TX-1,Completed
            01/04/2026,Service Fee,Connects,,, -$15.00,USD,TX-2,Completed
            01/05/2026,Withdrawal,Transfer to bank,,,"-$1,000.00",USD,TX-3,Completed
            01/06/2026,Fixed-price,Milestone 1,Beta,CTR-2,500.00,USD,TX-4,Pending
            01/07/2026,Hourly,Old payment,Acme,CTR-1,100.00,EUR,TX-5,Completed
            01/08/2026,Refund,Refund for contract,Acme,CTR-1,-50.00,USD,TX-6,Completed
            """);

        PlatformCsvParser.ParseResult result = new UpworkCsvParser().parse(document, "upwork.csv");
        List<ParsedPlatformRow> rows = result.rows();

        assertEquals(6, rows.size());
        assertEquals(PlatformIncome.EntryType.EARNING, rows.get(0).entryType());
        assertTrue(rows.get(0).selectedByDefault());
        assertTrue(rows.get(0).isImportable());
        assertEquals(1234.56, rows.get(0).netAmount(), 0.001);
        assertEquals("Acme", rows.get(0).clientName());
        assertEquals("TX-1", rows.get(0).externalId());

        assertEquals(PlatformIncome.EntryType.FEE, rows.get(1).entryType());
        assertFalse(rows.get(1).selectedByDefault());
        assertEquals(-15.00, rows.get(1).netAmount(), 0.001);

        assertEquals(PlatformIncome.EntryType.WITHDRAWAL, rows.get(2).entryType());
        assertFalse(rows.get(2).selectedByDefault());
        assertEquals(-1000.00, rows.get(2).netAmount(), 0.001);

        assertEquals(PlatformIncome.EntryType.EARNING, rows.get(3).entryType());
        assertFalse(rows.get(3).selectedByDefault(), "Pending clearance must not be counted yet");

        assertFalse(rows.get(4).selectedByDefault(), "Non-USD rows must not enter USD totals");
        assertTrue(rows.get(4).warning().contains("EUR"));

        assertEquals(PlatformIncome.EntryType.REFUND, rows.get(5).entryType());
        assertFalse(rows.get(5).selectedByDefault());
    }

    @Test
    void fiverrUsesGrossFeeAndNetColumnsWhenPresent() throws IOException {
        CsvDocument document = read("""
            Order Date,Order ID,Buyer,Amount,Fee,Net Amount,Currency,Status,Description
            01/03/2026,FO-1,Acme,100.00,20.00,80.00,USD,Completed,Logo design
            01/04/2026,FO-2,Beta,50.00,10.00,40.00,USD,Pending Clearance,Banner
            01/05/2026,FO-3,,100.00,20.00,80.00,USD,Completed,Withdrawal
            """);

        PlatformCsvParser.ParseResult result = new FiverrCsvParser().parse(document, "fiverr.csv");
        List<ParsedPlatformRow> rows = result.rows();

        assertEquals(3, rows.size());
        assertEquals(100.00, rows.get(0).grossAmount(), 0.001);
        assertEquals(20.00, rows.get(0).feeAmount(), 0.001);
        assertEquals(80.00, rows.get(0).netAmount(), 0.001);
        assertTrue(rows.get(0).selectedByDefault());

        assertFalse(rows.get(1).selectedByDefault());
        assertEquals(PlatformIncome.EntryType.WITHDRAWAL, rows.get(2).entryType());
        assertFalse(rows.get(2).selectedByDefault());
    }

    @Test
    void aMissingAmountColumnIsAUsefulFormatError() throws IOException {
        CsvDocument document = read("Date,Description\n2026-01-03,Test\n");

        CsvFormatException error = assertThrows(CsvFormatException.class,
            () -> new UpworkCsvParser().parse(document, "bad.csv"));
        assertTrue(error.getMessage().contains("amount"));
        assertTrue(error.getMessage().contains("Date"));
        assertTrue(error.getMessage().contains("Description"),
            "The real header row must be shown so unknown exports can be diagnosed: "
                + error.getMessage());
        assertEquals(List.of("amount"), error.getMissingFields());
    }

    @Test
    void aMissingDateColumnIsAUsefulFormatError() throws IOException {
        CsvDocument document = read("Description,Amount\nTest,100\n");

        CsvFormatException error = assertThrows(CsvFormatException.class,
            () -> new FiverrCsvParser().parse(document, "bad.csv"));
        assertTrue(error.getMessage().contains("date"));
        assertTrue(error.getMessage().contains("Description"));
        assertTrue(error.getMessage().contains("Amount"));
    }

    @Test
    void rowsWithoutAnIdGetAStableDeterministicHash() throws IOException {
        String csv = "Date,Type,Description,Client,Amount,Currency\n" +
            "2026-01-03,Hourly,Homepage,Acme,100.00,USD\n";
        UpworkCsvParser parser = new UpworkCsvParser();

        ParsedPlatformRow first = parser.parse(read(csv), "one.csv").rows().get(0);
        ParsedPlatformRow second = parser.parse(read(csv), "two.csv").rows().get(0);

        assertTrue(first.externalId().startsWith("hash:"));
        assertEquals(first.externalId(), second.externalId());
        assertNotEquals(first.externalId(),
            parser.parse(read(csv.replace("100.00", "101.00")), "three.csv").rows().get(0).externalId());
    }

    @Test
    void headersWithCurrencyQualifiersAndGigTitleAreRecognized() throws IOException {
        CsvDocument document = read("""
            Order Date (UTC),Order Amount (USD),Fee (USD),Net Amount (USD),Gig Title,Status
            01/03/2026,100.00,20.00,80.00,Logo design,Completed
            """);

        ParsedPlatformRow row = new FiverrCsvParser().parse(document, "fiverr.csv").rows().get(0);

        assertEquals(100.00, row.grossAmount(), 0.001);
        assertEquals(20.00, row.feeAmount(), 0.001);
        assertEquals(80.00, row.netAmount(), 0.001);
        assertEquals("Logo design", row.description());
        assertTrue(row.selectedByDefault());
    }

    @Test
    void blankGrossIsReconstructedFromNetPlusFee() throws IOException {
        CsvDocument document = read("""
            Order Date,Order ID,Buyer,Amount,Fee,Net Amount,Currency,Status,Description
            01/03/2026,FO-1,Acme,,20.00,80.00,USD,Completed,Logo design
            """);

        ParsedPlatformRow row = new FiverrCsvParser().parse(document, "fiverr.csv").rows().get(0);

        assertEquals(100.00, row.grossAmount(), 0.001);
        assertEquals(20.00, row.feeAmount(), 0.001);
        assertEquals(80.00, row.netAmount(), 0.001);
        assertTrue(row.selectedByDefault());
    }

    @Test
    void cancelledAndIncompleteRowsAreNeverSelected() throws IOException {
        CsvDocument document = read("""
            Date,Type,Description,Amount,Currency,Status
            01/03/2026,Order,Logo,100,USD,Cancelled
            01/04/2026,Order,Banner,100,USD,In progress
            01/05/2026,Order,Flyer,100,USD,Delivered
            """);

        List<ParsedPlatformRow> rows = new FiverrCsvParser().parse(document, "fiverr.csv").rows();

        assertEquals(PlatformIncome.EntryType.REFUND, rows.get(0).entryType());
        assertFalse(rows.get(0).selectedByDefault());
        assertEquals(PlatformIncome.EntryType.EARNING, rows.get(1).entryType());
        assertFalse(rows.get(1).selectedByDefault(), "An in-progress order must not count yet");
        assertTrue(rows.get(1).warning().contains("not completed"));
        assertTrue(rows.get(2).selectedByDefault());
    }

    @Test
    void negativeStatusesAreNotTreatedAsCompletedBySubstring() throws IOException {
        CsvDocument document = read("""
            Date,Type,Description,Amount,Currency,Status
            01/03/2026,Hourly,Logo,100,USD,Unpaid
            01/04/2026,Hourly,Logo,100,USD,Incomplete
            01/05/2026,Hourly,Logo,100,USD,Not delivered
            01/06/2026,Hourly,Logo,100,USD,Partially paid
            01/07/2026,Hourly,Logo,100,USD,In progress
            01/08/2026,Hourly,Logo,100,USD,Paid
            01/09/2026,Hourly,Logo,100,USD,Cleared
            01/10/2026,Hourly,Logo,100,USD,Completed
            """);

        List<ParsedPlatformRow> rows = new UpworkCsvParser().parse(document, "upwork.csv").rows();

        for (int i = 0; i < 5; i++) {
            assertFalse(rows.get(i).selectedByDefault(),
                "Status must not be treated as completed: " + rows.get(i).warning());
            assertTrue(rows.get(i).warning().contains("not completed"),
                "Row " + i + " warning: " + rows.get(i).warning());
        }
        for (int i = 5; i < rows.size(); i++) {
            assertTrue(rows.get(i).selectedByDefault(), "Expected a completed status");
        }
    }

    @Test
    void fiverrNegativeStatusesAreNotTreatedAsCompletedEither() throws IOException {
        CsvDocument document = read("""
            Date,Type,Description,Amount,Currency,Status
            01/03/2026,Order,Logo,100,USD,Unpaid
            01/04/2026,Order,Logo,100,USD,Incomplete
            01/05/2026,Order,Logo,100,USD,Not delivered
            01/06/2026,Order,Logo,100,USD,Completed
            """);

        List<ParsedPlatformRow> rows = new FiverrCsvParser().parse(document, "fiverr.csv").rows();

        for (int i = 0; i < 3; i++) {
            assertEquals(PlatformIncome.EntryType.EARNING, rows.get(i).entryType());
            assertFalse(rows.get(i).selectedByDefault());
        }
        assertTrue(rows.get(3).selectedByDefault());
    }

    @Test
    void aCancelledDescriptionWithoutAStatusColumnIsARefund() throws IOException {
        CsvDocument document = read("""
            Date,Type,Description,Amount,Currency
            01/03/2026,Order,Order cancelled,100,USD
            01/04/2026,Order,Order canceled,100,USD
            """);

        List<ParsedPlatformRow> upwork = new UpworkCsvParser().parse(document, "upwork.csv").rows();
        List<ParsedPlatformRow> fiverr = new FiverrCsvParser().parse(document, "fiverr.csv").rows();

        for (List<ParsedPlatformRow> rows : List.of(upwork, fiverr)) {
            assertEquals(PlatformIncome.EntryType.REFUND, rows.get(0).entryType());
            assertEquals(PlatformIncome.EntryType.REFUND, rows.get(1).entryType());
            assertFalse(rows.get(0).selectedByDefault());
            assertFalse(rows.get(1).selectedByDefault());
        }
    }

    @Test
    void upworkRefIdHeaderIsUsedAsTheExternalId() throws IOException {
        CsvDocument document = read("""
            Date,Type,Description,Amount,Currency,Ref ID
            01/03/2026,Hourly,Homepage,100.00,USD,UP-123
            """);

        ParsedPlatformRow row = new UpworkCsvParser().parse(document, "upwork.csv").rows().get(0);

        assertEquals("UP-123", row.externalId());
    }

    @Test
    void identicalRowsWithoutAnIdStageAsSeparateStableEntries() throws IOException {
        String csv = """
            Date,Type,Description,Client,Amount,Currency
            2026-01-03,Hourly,Homepage,Acme,100.00,USD
            2026-01-03,Hourly,Homepage,Acme,100.00,USD
            """;
        UpworkCsvParser parser = new UpworkCsvParser();

        List<ParsedPlatformRow> first = parser.parse(read(csv), "one.csv").rows();
        List<ParsedPlatformRow> second = parser.parse(read(csv), "two.csv").rows();

        assertEquals(2, first.size());
        assertNotEquals(first.get(0).externalId(), first.get(1).externalId());
        assertTrue(first.get(0).externalId().startsWith("hash:"));
        assertEquals(first.get(0).externalId(), second.get(0).externalId());
        assertEquals(first.get(1).externalId(), second.get(1).externalId());
        assertTrue(first.get(1).externalId().endsWith("#2"));
    }

    @Test
    void parsesSpacedDatesWithTimesAndCurrencyNames() throws IOException {
        CsvDocument document = read("\"Date\",Type,Amount,Currency\n" +
            "\"Jan 3, 2026 10:00 AM\",Hourly,100.00,US Dollar\n");

        ParsedPlatformRow row = new UpworkCsvParser().parse(document, "upwork.csv").rows().get(0);

        assertEquals("2026-01-03", row.occurredOn());
        assertEquals("USD", row.currency());
        assertTrue(row.selectedByDefault());
    }

    @Test
    void platformIsCarriedOnEveryRow() throws IOException {
        CsvDocument document = read("Date,Amount\n2026-01-03,100\n");
        assertEquals(Platform.UPWORK, new UpworkCsvParser().parse(document, "u.csv").rows().get(0).platform());
        assertEquals(Platform.FIVERR, new FiverrCsvParser().parse(document, "f.csv").rows().get(0).platform());
    }

    private CsvDocument read(String content) throws IOException {
        Path file = tempDir.resolve("test.csv");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return CsvReader.read(file);
    }
}
