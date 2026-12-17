package com.said.freelance.dao;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;
import com.said.freelance.service.imports.ParsedPlatformRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RevenueDaoTest {

    @TempDir
    Path tempDir;

    private final RevenueDao revenueDao = new RevenueDao();
    private final PlatformIncomeDao platformIncomeDao = new PlatformIncomeDao();

    @BeforeEach
    void setUp() {
        TestDatabase.useFreshDatabase(tempDir);
    }

    @Test
    void currentMonthCombinesDirectInvoicePaymentsAndImportedPlatformIncome() throws SQLException {
        insertPayment(100.00, "rev-1");
        stageAndImport(row("TX-1", 50.00, LocalDate.now().toString(), "USD"));
        stagePending(row("TX-2", 999.00, LocalDate.now().toString(), "USD"));
        stageAndImport(row("TX-3", 200.00, LocalDate.now().toString(), "EUR"));

        assertEquals(100.00, revenueDao.currentMonthInvoiceTotal(), 0.001);
        assertEquals(50.00, revenueDao.currentMonthPlatformTotal(), 0.001);
        assertEquals(150.00, revenueDao.currentMonthTotal(), 0.001);
        Map<String, Double> platformByCurrency = revenueDao.totalPlatformImportedNetByCurrency();
        assertEquals(50.00, platformByCurrency.get("USD"), 0.001);
        assertEquals(200.00, platformByCurrency.get("EUR"), 0.001);
    }

    @Test
    void monthlyChartIncludesBothSourcesAndIgnoresPendingRows() throws SQLException {
        insertPayment(100.00, "rev-1");
        stageAndImport(row("TX-1", 50.00, LocalDate.now().toString(), "USD"));
        stagePending(row("TX-2", 999.00, LocalDate.now().toString(), "USD"));

        List<RevenueDao.MonthTotal> months = revenueDao.lastSixMonths();
        assertEquals(1, months.size());
        assertEquals(YearMonth.now().toString(), months.get(0).month());
        assertEquals(150.00, months.get(0).totalsByCurrency().get("USD"), 0.001);
        assertTrue(months.get(0).totalsByCurrency().get("USD") > 0);
    }

    @Test
    void importedFeesAndWithdrawalsNeverReduceRevenue() throws SQLException {
        insertPayment(100.00, "rev-1");
        stageAndImport(row("TX-1", 50.00, LocalDate.now().toString(), "USD"));
        stageAndImport(row("TX-FEE", -10.00, LocalDate.now().toString(), "USD",
            PlatformIncome.EntryType.FEE));
        stageAndImport(row("TX-WD", -500.00, LocalDate.now().toString(), "USD",
            PlatformIncome.EntryType.WITHDRAWAL));

        assertEquals(100.00, revenueDao.currentMonthInvoiceTotal(), 0.001);
        assertEquals(50.00, revenueDao.currentMonthPlatformTotal(), 0.001);
        assertEquals(150.00, revenueDao.currentMonthTotal(), 0.001);
        assertEquals(150.00, revenueDao.lastSixMonths().get(0).totalsByCurrency().get("USD"), 0.001);
    }

    @Test
    void noRevenueReturnsZeroAndAnEmptyChart() throws SQLException {
        assertEquals(0.0, revenueDao.currentMonthTotal(), 0.001);
        assertTrue(revenueDao.lastSixMonths().isEmpty());
    }

    @Test
    void directPaymentsAreGroupedByTheirOwnCurrency() throws SQLException {
        insertPayment(100.00, "USD", "rev-usd");
        insertPayment(90.00, "EUR", "rev-eur");
        stageAndImport(row("TX-USD", 50.00, LocalDate.now().toString(), "USD"));
        stageAndImport(row("TX-EUR", 40.00, LocalDate.now().toString(), "EUR"));

        Map<String, Double> totals = revenueDao.currentMonthTotalsByCurrency();
        assertEquals(150.00, totals.get("USD"), 0.001);
        assertEquals(130.00, totals.get("EUR"), 0.001);

        // Single-number callers are USD-only on purpose: adding EUR cents to
        // USD cents without an exchange rate would be wrong.
        assertEquals(150.00, revenueDao.currentMonthTotal(), 0.001);
        assertEquals(100.00, revenueDao.currentMonthInvoiceTotal(), 0.001);
    }

    private void insertPayment(double amount, String messageId) throws SQLException {
        insertPayment(amount, "USD", messageId);
    }

    private void insertPayment(double amount, String currency, String messageId) throws SQLException {
        TestDatabase.execute(
            "INSERT INTO payment_events " +
            "(invoice_number, amount, currency, source, status, message_id, processed_at) " +
            "VALUES ('INV-TEST-1', ?, ?, 'MANUAL', 'MATCHED', ?, datetime('now'))",
            amount, currency, messageId);
    }

    private void stageAndImport(ParsedPlatformRow row) throws SQLException {
        platformIncomeDao.stage(List.of(row));
        int id = platformIncomeDao.listByStatus(Platform.UPWORK, PlatformIncome.Status.PENDING)
            .stream()
            .filter(pending -> pending.getExternalId().equals(row.externalId()))
            .findFirst().orElseThrow().getId();
        platformIncomeDao.markImported(List.of(id), null, null);
    }

    private void stagePending(ParsedPlatformRow row) throws SQLException {
        platformIncomeDao.stage(List.of(row));
    }

    private ParsedPlatformRow row(String externalId, double net, String date, String currency) {
        return row(externalId, net, date, currency, PlatformIncome.EntryType.EARNING);
    }

    private ParsedPlatformRow row(String externalId, double net, String date, String currency,
                                  PlatformIncome.EntryType entryType) {
        return new ParsedPlatformRow(
            Platform.UPWORK,
            externalId,
            entryType,
            date,
            "Homepage",
            "Acme",
            "CTR-1",
            net,
            0.0,
            net,
            currency,
            "test.csv",
            "raw",
            true,
            "");
    }
}
