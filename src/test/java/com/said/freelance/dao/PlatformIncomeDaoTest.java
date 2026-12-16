package com.said.freelance.dao;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;
import com.said.freelance.service.imports.ParsedPlatformRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformIncomeDaoTest {

    @TempDir
    Path tempDir;

    private final PlatformIncomeDao dao = new PlatformIncomeDao();

    @BeforeEach
    void setUp() {
        TestDatabase.useFreshDatabase(tempDir);
    }

    @Test
    void stagingIsIdempotentAndDoesNotResurrectImportedRows() throws SQLException {
        PlatformIncomeDao.StageResult first = dao.stage(List.of(
            row("TX-1", 100, "Acme"),
            row("TX-2", 200, "Beta")));
        assertEquals(2, first.inserted());
        assertEquals(0, first.duplicates());

        int importedId = pending().stream()
            .filter(row -> row.getExternalId().equals("TX-1"))
            .findFirst().orElseThrow().getId();
        assertEquals(1, dao.markImported(List.of(importedId), null, null));

        PlatformIncomeDao.StageResult second = dao.stage(List.of(
            row("TX-1", 100, "Acme"),
            row("TX-2", 200, "Beta")));
        assertEquals(0, second.inserted());
        assertEquals(2, second.duplicates());
        assertEquals(1, dao.countByStatus(Platform.UPWORK, PlatformIncome.Status.PENDING));
        assertEquals(1, dao.countByStatus(Platform.UPWORK, PlatformIncome.Status.IMPORTED));
    }

    @Test
    void markImportedStoresTheClientAndProjectMatch() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        int projectId = TestDatabase.insertProject(clientId, "Website");
        dao.stage(List.of(row("TX-1", 100, "Acme")));
        int id = pending().get(0).getId();

        assertEquals(1, dao.markImported(List.of(id), clientId, projectId));

        PlatformIncome imported = dao.findById(id).orElseThrow();
        assertEquals(PlatformIncome.Status.IMPORTED, imported.getStatus());
        assertEquals(clientId, imported.getMatchedClientId());
        assertEquals(projectId, imported.getMatchedProjectId());
        assertEquals("Acme", imported.getMatchedClientName());
        assertEquals("Website", imported.getMatchedProjectName());
    }

    @Test
    void autoMatchLinksAnExactUniqueClientNameCaseInsensitively() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme Studio");
        dao.stage(List.of(row("TX-1", 100, "acme studio")));

        assertEquals(1, dao.autoMatchClients());

        PlatformIncome matched = pending().get(0);
        assertEquals(clientId, matched.getMatchedClientId());
        assertEquals("Acme Studio", matched.getMatchedClientName());
    }

    @Test
    void autoMatchLeavesAmbiguousNamesForManualReview() throws SQLException {
        TestDatabase.insertClient("Acme");
        TestDatabase.insertClient("Acme");
        dao.stage(List.of(row("TX-1", 100, "Acme")));

        assertEquals(0, dao.autoMatchClients());
        assertNull(pending().get(0).getMatchedClientId());
    }

    @Test
    void ignoredRowsStayIgnoredAfterAReimport() throws SQLException {
        dao.stage(List.of(row("TX-1", 100, "Acme")));
        int id = pending().get(0).getId();

        assertEquals(1, dao.markIgnored(List.of(id)));
        assertEquals(0, dao.countByStatus(Platform.UPWORK, PlatformIncome.Status.PENDING));
        assertEquals(1, dao.countByStatus(Platform.UPWORK, PlatformIncome.Status.IGNORED));
        assertEquals(0, dao.markImported(List.of(id), null, null),
            "An ignored row must not be imported by a stale selection");

        PlatformIncomeDao.StageResult reimport = dao.stage(List.of(row("TX-1", 100, "Acme")));
        assertEquals(0, reimport.inserted());
        assertEquals(1, reimport.duplicates());
        assertTrue(pending().isEmpty());
        assertEquals(PlatformIncome.Status.IGNORED, dao.findById(id).orElseThrow().getStatus());
    }

    @Test
    void aPendingRowIsRefreshedWhenTheSameTransactionLaterCompletes() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        dao.stage(List.of(row("TX-1", 100, "Acme", "Pending clearance — not counted yet.")));
        int id = pending().get(0).getId();
        dao.updateMatch(List.of(id), clientId, null);
        assertFalse(dao.findById(id).orElseThrow().isImportable());

        PlatformIncomeDao.StageResult reimport =
            dao.stage(List.of(row("TX-1", 100, "Acme", "")));

        assertEquals(0, reimport.inserted());
        assertEquals(1, reimport.updated());
        PlatformIncome refreshed = dao.findById(id).orElseThrow();
        assertTrue(refreshed.isImportable(),
            "A completed re-import must make the pending row importable");
        assertEquals(clientId, refreshed.getMatchedClientId(),
            "Refreshing must preserve a manual client match");
    }

    @Test
    void anImportedRowIsNeverChangedByAReimport() throws SQLException {
        dao.stage(List.of(row("TX-1", 100, "Acme")));
        int id = pending().get(0).getId();
        assertEquals(1, dao.markImported(List.of(id), null, null));

        PlatformIncomeDao.StageResult reimport =
            dao.stage(List.of(row("TX-1", 999, "Different client", "")));

        assertEquals(0, reimport.inserted());
        assertEquals(0, reimport.updated());
        assertEquals(100.0, dao.findById(id).orElseThrow().getNetAmount(), 0.001);
        assertEquals(PlatformIncome.Status.IMPORTED, dao.findById(id).orElseThrow().getStatus());
    }

    @Test
    void ignoredRowsCanBeRestoredToPending() throws SQLException {
        dao.stage(List.of(row("TX-1", 100, "Acme")));
        int id = pending().get(0).getId();
        assertEquals(1, dao.markIgnored(List.of(id)));

        assertEquals(1, dao.restorePending(List.of(id)));

        PlatformIncome restored = dao.findById(id).orElseThrow();
        assertEquals(PlatformIncome.Status.PENDING, restored.getStatus());
        assertNull(TestDatabase.queryString(
            "SELECT imported_at FROM platform_income WHERE id = ?", id));
        assertEquals(0, dao.restorePending(List.of(id)),
            "Only ignored rows can be restored");
    }

    @Test
    void markImportedIdsReturnsOnlyRowsThatActuallyTransitioned() throws SQLException {
        dao.stage(List.of(row("TX-1", 100, "Acme"), row("TX-2", 200, "Beta")));
        List<PlatformIncome> rows = pending();
        int ignoredId = rows.stream().filter(r -> r.getExternalId().equals("TX-2"))
            .findFirst().orElseThrow().getId();
        int importedId = rows.stream().filter(r -> r.getExternalId().equals("TX-1"))
            .findFirst().orElseThrow().getId();
        dao.markIgnored(List.of(ignoredId));

        List<Integer> transitioned =
            dao.markImportedIds(List.of(importedId, ignoredId), null, null);

        assertEquals(List.of(importedId), transitioned);
    }

    @Test
    void reviewNoteSurvivesStagingSoPendingRowsStayUnchecked() throws SQLException {
        ParsedPlatformRow pending = new ParsedPlatformRow(
            Platform.UPWORK,
            "TX-PENDING",
            PlatformIncome.EntryType.EARNING,
            "2026-01-03",
            "Homepage",
            "Acme",
            "CTR-1",
            100.0,
            0.0,
            100.0,
            "USD",
            "test.csv",
            "raw",
            false,
            "Pending clearance — not counted yet.");

        dao.stage(List.of(pending));

        PlatformIncome reloaded = pending().get(0);
        assertFalse(reloaded.isImportable(), "A pending-clearance row must not be checked by default");
        assertTrue(reloaded.warning().contains("Pending clearance"));
    }

    @Test
    void updateMatchCanBeAppliedBeforeImport() throws SQLException {
        int clientId = TestDatabase.insertClient("Acme");
        dao.stage(List.of(row("TX-1", 100, "Acme")));
        int id = pending().get(0).getId();

        assertEquals(1, dao.updateMatch(List.of(id), clientId, null));

        PlatformIncome pending = dao.findById(id).orElseThrow();
        assertEquals(clientId, pending.getMatchedClientId());
        assertNull(pending.getMatchedProjectId());
        assertNotNull(pending.getOccurredOnFormatted());

        // Importing without new match arguments must keep the applied match.
        assertEquals(1, dao.markImported(List.of(id), null, null));
        assertEquals(clientId, dao.findById(id).orElseThrow().getMatchedClientId());
    }

    private List<PlatformIncome> pending() throws SQLException {
        return dao.listByStatus(Platform.UPWORK, PlatformIncome.Status.PENDING);
    }

    private ParsedPlatformRow row(String externalId, double net, String client) {
        return row(externalId, net, client, "");
    }

    private ParsedPlatformRow row(String externalId, double net, String client, String warning) {
        return new ParsedPlatformRow(
            Platform.UPWORK,
            externalId,
            PlatformIncome.EntryType.EARNING,
            "2026-01-03",
            "Homepage",
            client,
            "CTR-1",
            net,
            0.0,
            net,
            "USD",
            "test.csv",
            "raw",
            warning.isBlank(),
            warning);
    }
}
