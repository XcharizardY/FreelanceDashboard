package com.said.freelance.dao;

import com.said.freelance.model.Platform;
import com.said.freelance.model.PlatformIncome;
import com.said.freelance.service.imports.ParsedPlatformRow;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Persistence for the platform-income ledger. Staging is idempotent:
 * (platform, external_id) is unique, so re-importing the same export cannot
 * double-count a payout.
 *
 * <p>A row that is still {@code PENDING} is refreshed from the latest export,
 * so a pending clearance that later completes becomes importable. Rows that
 * were already imported or ignored are never changed or resurrected by a
 * re-import.</p>
 */
public class PlatformIncomeDao {

    public record StageResult(int inserted, int updated, int unchanged) {
        /** Rows that already existed and were not inserted by this import. */
        public int duplicates() {
            return updated + unchanged;
        }
    }

    public StageResult stage(List<ParsedPlatformRow> rows) throws SQLException {
        if (rows.isEmpty()) return new StageResult(0, 0, 0);

        int inserted = 0;
        int updated = 0;
        int unchanged = 0;
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                for (ParsedPlatformRow row : rows) {
                    Existing existing = findExisting(conn, row);
                    if (existing == null) {
                        if (insert(conn, row)) inserted++;
                        else unchanged++;
                    } else if ("PENDING".equals(existing.status()) && existing.differsFrom(row)) {
                        updatePending(conn, row);
                        updated++;
                    } else {
                        unchanged++;
                    }
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
        return new StageResult(inserted, updated, unchanged);
    }

    private Existing findExisting(Connection conn, ParsedPlatformRow row) throws SQLException {
        String sql = "SELECT status, entry_type, occurred_on, description, client_name, contract_ref, " +
            "gross_amount, fee_amount, net_amount, currency, source_file, raw_row, review_note " +
            "FROM platform_income WHERE platform = ? AND external_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, row.platform().name());
            stmt.setString(2, row.externalId());
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) return null;
                return new Existing(
                    rs.getString("status"),
                    rs.getString("entry_type"),
                    rs.getString("occurred_on"),
                    rs.getString("description"),
                    rs.getString("client_name"),
                    rs.getString("contract_ref"),
                    nullableDouble(rs, "gross_amount"),
                    nullableDouble(rs, "fee_amount"),
                    rs.getDouble("net_amount"),
                    rs.getString("currency"),
                    rs.getString("source_file"),
                    rs.getString("raw_row"),
                    rs.getString("review_note"));
            }
        }
    }

    private boolean insert(Connection conn, ParsedPlatformRow row) throws SQLException {
        String sql = "INSERT INTO platform_income " +
            "(platform, external_id, entry_type, occurred_on, description, client_name, " +
            " contract_ref, gross_amount, fee_amount, net_amount, currency, source_file, raw_row, " +
            " review_note, status) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING') " +
            "ON CONFLICT(platform, external_id) DO NOTHING";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            bindRow(stmt, row);
            return stmt.executeUpdate() > 0;
        }
    }

    private void updatePending(Connection conn, ParsedPlatformRow row) throws SQLException {
        String sql = "UPDATE platform_income SET " +
            "entry_type = ?, occurred_on = ?, description = ?, client_name = ?, contract_ref = ?, " +
            "gross_amount = ?, fee_amount = ?, net_amount = ?, currency = ?, source_file = ?, " +
            "raw_row = ?, review_note = ? " +
            "WHERE platform = ? AND external_id = ? AND status = 'PENDING'";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, row.entryType().dbValue());
            stmt.setString(2, row.occurredOn());
            stmt.setString(3, row.description());
            stmt.setString(4, row.clientName());
            stmt.setString(5, row.contractRef());
            setNullableDouble(stmt, 6, row.grossAmount());
            setNullableDouble(stmt, 7, row.feeAmount());
            stmt.setDouble(8, row.netAmount());
            stmt.setString(9, row.currency());
            stmt.setString(10, row.sourceFile());
            stmt.setString(11, row.rawRow());
            stmt.setString(12, warning(row));
            stmt.setString(13, row.platform().name());
            stmt.setString(14, row.externalId());
            stmt.executeUpdate();
        }
    }

    private void bindRow(PreparedStatement stmt, ParsedPlatformRow row) throws SQLException {
        stmt.setString(1, row.platform().name());
        stmt.setString(2, row.externalId());
        stmt.setString(3, row.entryType().dbValue());
        stmt.setString(4, row.occurredOn());
        stmt.setString(5, row.description());
        stmt.setString(6, row.clientName());
        stmt.setString(7, row.contractRef());
        setNullableDouble(stmt, 8, row.grossAmount());
        setNullableDouble(stmt, 9, row.feeAmount());
        stmt.setDouble(10, row.netAmount());
        stmt.setString(11, row.currency());
        stmt.setString(12, row.sourceFile());
        stmt.setString(13, row.rawRow());
        stmt.setString(14, warning(row));
    }

    private static String warning(ParsedPlatformRow row) {
        return row.warning() == null || row.warning().isBlank() ? null : row.warning();
    }

    private record Existing(
        String status,
        String entryType,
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
        String reviewNote) {

        boolean differsFrom(ParsedPlatformRow row) {
            return !Objects.equals(entryType, row.entryType().dbValue())
                || !Objects.equals(occurredOn, row.occurredOn())
                || !Objects.equals(description, row.description())
                || !Objects.equals(clientName, row.clientName())
                || !Objects.equals(contractRef, row.contractRef())
                || !Objects.equals(grossAmount, row.grossAmount())
                || !Objects.equals(feeAmount, row.feeAmount())
                || Double.compare(netAmount, row.netAmount()) != 0
                || !Objects.equals(currency, row.currency())
                || !Objects.equals(sourceFile, row.sourceFile())
                || !Objects.equals(rawRow, row.rawRow())
                || !Objects.equals(reviewNote, warning(row));
        }
    }

    public List<PlatformIncome> listByStatus(Platform platform, PlatformIncome.Status status) throws SQLException {
        String sql = "SELECT pi.*, c.name AS matched_client_name, p.name AS matched_project_name " +
            "FROM platform_income pi " +
            "LEFT JOIN clients c ON c.id = pi.matched_client_id " +
            "LEFT JOIN projects p ON p.id = pi.matched_project_id " +
            "WHERE pi.platform = ? AND pi.status = ? " +
            "ORDER BY pi.occurred_on DESC, pi.id DESC";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, platform.name());
            stmt.setString(2, status.dbValue());
            try (ResultSet rs = stmt.executeQuery()) {
                List<PlatformIncome> rows = new ArrayList<>();
                while (rs.next()) rows.add(map(rs));
                return rows;
            }
        }
    }

    public int markImported(List<Integer> ids, Integer clientId, Integer projectId) throws SQLException {
        return markImportedIds(ids, clientId, projectId).size();
    }

    /**
     * Imports only the rows that are still pending and returns exactly those
     * ids. The UI uses this for its confirmation total so a stale selection
     * (for example a row ignored in another view) cannot claim revenue that
     * was never actually recorded.
     */
    public List<Integer> markImportedIds(List<Integer> ids, Integer clientId, Integer projectId)
            throws SQLException {
        if (ids == null || ids.isEmpty()) return List.of();

        List<Integer> uniqueIds = new ArrayList<>(new LinkedHashSet<>(ids));
        List<Integer> updated = new ArrayList<>();
        String sql = "UPDATE platform_income SET status = 'IMPORTED', imported_at = CURRENT_TIMESTAMP, " +
            "matched_client_id = COALESCE(?, matched_client_id), " +
            "matched_project_id = COALESCE(?, matched_project_id) " +
            "WHERE id = ? AND status = 'PENDING'";
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                for (Integer id : uniqueIds) {
                    setNullableInt(stmt, 1, clientId);
                    setNullableInt(stmt, 2, projectId);
                    stmt.setInt(3, id);
                    if (stmt.executeUpdate() == 1) updated.add(id);
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
        return updated;
    }

    public int markIgnored(List<Integer> ids) throws SQLException {
        if (ids.isEmpty()) return 0;
        String sql = "UPDATE platform_income SET status = 'IGNORED' " +
            "WHERE id IN (" + placeholders(ids.size()) + ") AND status = 'PENDING'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            int index = 1;
            for (Integer id : ids) stmt.setInt(index++, id);
            return stmt.executeUpdate();
        }
    }

    /**
     * Reverses an accidental Ignore. Restored rows return to the pending
     * review queue and a later import can refresh their classification.
     */
    public int restorePending(List<Integer> ids) throws SQLException {
        if (ids == null || ids.isEmpty()) return 0;
        List<Integer> uniqueIds = new ArrayList<>(new LinkedHashSet<>(ids));
        String sql = "UPDATE platform_income SET status = 'PENDING', imported_at = NULL " +
            "WHERE id IN (" + placeholders(uniqueIds.size()) + ") AND status = 'IGNORED'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            int index = 1;
            for (Integer id : uniqueIds) stmt.setInt(index++, id);
            return stmt.executeUpdate();
        }
    }

    public int updateMatch(List<Integer> ids, Integer clientId, Integer projectId) throws SQLException {
        if (ids.isEmpty()) return 0;
        String sql = "UPDATE platform_income SET matched_client_id = ?, matched_project_id = ? " +
            "WHERE id IN (" + placeholders(ids.size()) + ") AND status = 'PENDING'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            setNullableInt(stmt, 1, clientId);
            setNullableInt(stmt, 2, projectId);
            int index = 3;
            for (Integer id : ids) stmt.setInt(index++, id);
            return stmt.executeUpdate();
        }
    }

    /**
     * Links pending rows to a client when the CSV's client name matches
     * exactly one local client (case-insensitive). Ambiguous names stay
     * unmatched so the user can choose.
     */
    public int autoMatchClients() throws SQLException {
        String sql = "UPDATE platform_income SET matched_client_id = (" +
            "  SELECT c.id FROM clients c " +
            "  WHERE lower(trim(c.name)) = lower(trim(platform_income.client_name))" +
            ") WHERE status = 'PENDING' AND matched_client_id IS NULL " +
            "AND client_name IS NOT NULL AND trim(client_name) <> '' " +
            "AND (SELECT COUNT(*) FROM clients c " +
            "     WHERE lower(trim(c.name)) = lower(trim(platform_income.client_name))) = 1";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            return stmt.executeUpdate();
        }
    }

    public Optional<PlatformIncome> findById(int id) throws SQLException {
        String sql = "SELECT pi.*, c.name AS matched_client_name, p.name AS matched_project_name " +
            "FROM platform_income pi " +
            "LEFT JOIN clients c ON c.id = pi.matched_client_id " +
            "LEFT JOIN projects p ON p.id = pi.matched_project_id " +
            "WHERE pi.id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public int countByStatus(Platform platform, PlatformIncome.Status status) throws SQLException {
        String sql = "SELECT COUNT(*) FROM platform_income WHERE platform = ? AND status = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, platform.name());
            stmt.setString(2, status.dbValue());
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private PlatformIncome map(ResultSet rs) throws SQLException {
        Double gross = nullableDouble(rs, "gross_amount");
        Double fee = nullableDouble(rs, "fee_amount");
        Integer clientId = nullableInt(rs, "matched_client_id");
        Integer projectId = nullableInt(rs, "matched_project_id");
        return new PlatformIncome(
            rs.getInt("id"),
            Platform.from(rs.getString("platform")),
            rs.getString("external_id"),
            PlatformIncome.EntryType.fromDb(rs.getString("entry_type")),
            rs.getString("occurred_on"),
            rs.getString("description"),
            rs.getString("client_name"),
            rs.getString("contract_ref"),
            gross,
            fee,
            rs.getDouble("net_amount"),
            rs.getString("currency"),
            PlatformIncome.Status.fromDb(rs.getString("status")),
            clientId,
            projectId,
            rs.getString("matched_client_name"),
            rs.getString("matched_project_name"),
            rs.getString("review_note")
        );
    }

    private static String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    private static void setNullableDouble(PreparedStatement stmt, int index, Double value) throws SQLException {
        if (value == null) stmt.setNull(index, java.sql.Types.REAL);
        else stmt.setDouble(index, value);
    }

    private static void setNullableInt(PreparedStatement stmt, int index, Integer value) throws SQLException {
        if (value == null) stmt.setNull(index, java.sql.Types.INTEGER);
        else stmt.setInt(index, value);
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
