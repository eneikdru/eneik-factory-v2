package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persistence for retrieval telemetry. Plain JDBC on purpose: the slice needs
 * exactly two tables and no ORM mapping surface.
 */
public final class RetrievalTelemetryRepository {

    public enum RunStatus { COMPLETED, DEGRADED }

    public enum TieBreak { NONE, WEIGHT, RECENCY, SLOT_ID }

    public record Selection(String slotId, BigDecimal effectiveWeight, TieBreak tieBreak, int rank) {
        public Selection {
            Objects.requireNonNull(slotId, "slotId");
            Objects.requireNonNull(effectiveWeight, "effectiveWeight");
            Objects.requireNonNull(tieBreak, "tieBreak");
            if (rank < 0) {
                throw new IllegalArgumentException("rank must be >= 0");
            }
        }
    }

    public record RunRecord(String runId, String queryHash, RunStatus status,
                            String failedSlotId, Instant createdAt) {
        public RunRecord {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(queryHash, "queryHash");
            Objects.requireNonNull(status, "status");
            if (status == RunStatus.DEGRADED && failedSlotId == null) {
                throw new IllegalArgumentException("a degraded run must name the failed slot");
            }
            if (status == RunStatus.COMPLETED && failedSlotId != null) {
                throw new IllegalArgumentException("a completed run must not name a failed slot");
            }
        }
    }

    private final Connection connection;

    public RetrievalTelemetryRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Writes the run header and all selections in one transaction so a run is
     * never observable without its evidence.
     */
    public void saveRun(RunRecord run, List<Selection> selections) throws SQLException {
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(selections, "selections");
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            insertRun(run);
            for (Selection selection : selections) {
                insertSelection(run.runId(), selection);
            }
            connection.commit();
        } catch (SQLException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    private void insertRun(RunRecord run) throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_id, query_hash, status, failed_slot_id, created_at) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, run.runId());
            statement.setString(2, run.queryHash());
            statement.setString(3, run.status().name());
            statement.setString(4, run.failedSlotId());
            Instant createdAt = run.createdAt() == null ? Instant.now() : run.createdAt();
            statement.setTimestamp(5, Timestamp.from(createdAt));
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, Selection selection) throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(run_id, slot_id, effective_weight, tie_break, selection_rank) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            statement.setString(2, selection.slotId());
            statement.setBigDecimal(3, selection.effectiveWeight());
            statement.setString(4, selection.tieBreak().name());
            statement.setInt(5, selection.rank());
            statement.executeUpdate();
        }
    }

    /** Returns every selection of a run in descending effective weight, slot id as stable tie-break. */
    public List<Selection> findSelectionsByRunId(String runId) throws SQLException {
        String sql = "SELECT slot_id, effective_weight, tie_break, selection_rank "
                + "FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, slot_id ASC";
        List<Selection> selections = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    selections.add(new Selection(
                            rows.getString("slot_id"),
                            rows.getBigDecimal("effective_weight"),
                            TieBreak.valueOf(rows.getString("tie_break")),
                            rows.getInt("selection_rank")));
                }
            }
        }
        return selections;
    }

    /**
     * Purges runs created strictly before the retention cutoff. Selections are
     * removed by ON DELETE CASCADE, so newer runs keep referential integrity.
     */
    public int purgeRunsOlderThan(Instant cutoff) throws SQLException {
        String sql = "DELETE FROM retrieval_run WHERE created_at < ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.from(cutoff));
            return statement.executeUpdate();
        }
    }
}
