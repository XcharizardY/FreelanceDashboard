package com.said.freelance.dao;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;
import com.said.freelance.service.imports.PlatformImportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * End-to-end check for the import service: real CSV file, real parser, real
 * SQLite staging. The DAO/parser unit tests cover the individual rules; this
 * verifies they are wired together and that re-importing stays idempotent.
 */
class PlatformImportServiceTest {

    @TempDir
    Path tempDir;

    private final PlatformImportService importService = new PlatformImportService();
    private final PlatformIncomeDao platformIncomeDao = new PlatformIncomeDao();

    @BeforeEach
    void setUp() {
        TestDatabase.useFreshDatabase(tempDir);
    }

    @Test
    void stagesAnExportAndASecondImportOnlyFindsDuplicates() throws IOException, SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        Path csv = tempDir.resolve("upwork-transactions.csv");
        Files.writeString(csv, """
            Date,Type,Description,Client,Contract ID,Amount,Currency,Transaction ID,Status
            01/03/2026,Hourly,Homepage,Acme,CTR-1,100.00,USD,TX-1,Completed
            01/04/2026,Service Fee,Connects,,, -15.00,USD,TX-2,Completed
            01/05/2026,Hourly,Banner,Acme,CTR-2,50.00,USD,TX-3,Pending
            01/06/2026,Hourly,Old job,Acme,CTR-3,40.00,EUR,TX-4,Completed
            """, StandardCharsets.UTF_8);

        PlatformImportService.StageSummary first = importService.stage(Platform.UPWORK, csv);

        assertEquals(4, first.parsedRows());
        assertEquals(4, first.newRows());
        assertEquals(0, first.duplicateRows());
        assertEquals(1, first.importableRows());
        assertEquals("upwork-transactions.csv", first.fileName());

        List<PlatformIncome> pending = platformIncomeDao.listByStatus(
            Platform.UPWORK, PlatformIncome.Status.PENDING);
        assertEquals(4, pending.size());
        PlatformIncome homepage = pending.stream()
            .filter(row -> row.getExternalId().equals("TX-1"))
            .findFirst().orElseThrow();
        assertEquals(clientId, homepage.getMatchedClientId(),
            "A unique client name should be matched automatically");

        PlatformImportService.StageSummary second = importService.stage(Platform.UPWORK, csv);

        assertEquals(0, second.newRows());
        assertEquals(4, second.duplicateRows());
        assertEquals(4, platformIncomeDao.countByStatus(
            Platform.UPWORK, PlatformIncome.Status.PENDING));
    }

    @Test
    void aPendingRowBecomesImportableWhenALaterExportCompletesIt()
            throws IOException, SQLException {
        Path csv = tempDir.resolve("upwork-pending.csv");
        Files.writeString(csv, """
            Date,Type,Description,Client,Amount,Currency,Transaction ID,Status
            01/03/2026,Hourly,Homepage,Acme,100.00,USD,TX-1,Pending
            """, StandardCharsets.UTF_8);

        PlatformImportService.StageSummary first = importService.stage(Platform.UPWORK, csv);
        assertEquals(1, first.newRows());
        assertEquals(0, first.importableRows());

        Files.writeString(csv, """
            Date,Type,Description,Client,Amount,Currency,Transaction ID,Status
            01/03/2026,Hourly,Homepage,Acme,100.00,USD,TX-1,Completed
            """, StandardCharsets.UTF_8);

        PlatformImportService.StageSummary second = importService.stage(Platform.UPWORK, csv);

        assertEquals(0, second.newRows());
        assertEquals(1, second.updatedRows());
        assertEquals(1, second.importableRows());
        assertEquals(1, platformIncomeDao.countByStatus(
            Platform.UPWORK, PlatformIncome.Status.PENDING));
        assertEquals(1, platformIncomeDao.listByStatus(
            Platform.UPWORK, PlatformIncome.Status.PENDING).stream()
            .filter(PlatformIncome::isImportable).count());
    }

    @Test
    void identicalNoIdRowsAreStagedSeparatelyAndReimportStably()
            throws IOException, SQLException {
        Path csv = tempDir.resolve("upwork-no-id.csv");
        Files.writeString(csv, """
            Date,Type,Description,Client,Amount,Currency
            01/03/2026,Hourly,Homepage,Acme,100.00,USD
            01/03/2026,Hourly,Homepage,Acme,100.00,USD
            """, StandardCharsets.UTF_8);

        assertEquals(2, importService.stage(Platform.UPWORK, csv).newRows());
        PlatformImportService.StageSummary reimport = importService.stage(Platform.UPWORK, csv);

        assertEquals(0, reimport.newRows());
        assertEquals(0, reimport.updatedRows());
        assertEquals(2, reimport.unchangedRows());
        assertEquals(2, platformIncomeDao.countByStatus(
            Platform.UPWORK, PlatformIncome.Status.PENDING));
    }
}
