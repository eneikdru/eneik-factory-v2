package com.eneik.retrieval.audit;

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
 * Persistence for retrieval decisions (BARCAN-TAG-08).
 *
 * <p>Every retrieval run is stored with the selections it made: the selected
 * slot ids, their effective weights and the tie-break that was applied. A run
 * whose slot load failed is stored as degraded (never as failed) and carries
 * the failed slot id.</p>
 *
 * <p>Status transitions are written with an atomically-guarded
 * {@code UPDATE ... WHERE run_id = ? AND status = ?} so a concurrent writer
 * cannot resurrect a terminal run.</p>
 */
public final class RetrievalAuditRepository {

    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_DEGRADED = "DEGRADED";
    public static final String STATUS_FAILED = "FAILED";

    private final Connection connection;

    public RetrievalAuditRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /** One stored selection: slot id, effective weight and the tie-break applied. */
    public record Selection(String slotId, BigDecimal effectiveWeight, String tieBreak, int rankPosition) {
        public Selection {
            Objects.requireNonNull(slotId, "slotId");
            Objects.requireNonNull(effectiveWeight, "effectiveWeight");
            Objects.requireNonNull(tieBreak, "tieBreak");
            if (effectiveWeight.signum() < 0) {
                throw new IllegalArgumentException("effectiveWeight must be non-negative");
            }
            if (rankPosition < 1) {
                throw new IllegalArgumentException("rankPosition must be >= 1");
            }
        }
    }

    /** A stored run together with its selections, in weight order. */
    public record RunRecord(String runId, String queryHash, String status, boolean degraded,
                            String failedSlotId, Instant createdAt, List<Selection> selections) {
    }

    /**
     * Stores a completed run and its selections in one transaction.
     * Idempotent: re-storing the same run id with the same selections is a no-op.
     */
    public void storeCompletedRun(String runId, String queryHash, List<Selection> selections)
            throws SQLException {
        storeRun(runId, queryHash, STATUS_COMPLETED, null, selections);
    }

    /**
     * Stores a degraded run: the slot load failed, so the run is marked
     * degraded (not failed) and records the failed slot id.
     */
    public void storeDegradedRun(String runId, String queryHash, String failedSlotId,
                                 List<Selection> selections) throws SQLException {
        Objects.requireNonNull(failedSlotId, "failedSlotId");
        storeRun(runId, queryHash, STATUS_DEGRADED, failedSlotId, selections);
    }

    private void storeRun(String runId, String queryHash, String status, String failedSlotId,
                          List<Selection> selections) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(queryHash, "queryHash");
        Objects.requireNonNull(selections, "selections");

        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            boolean degraded = STATUS_DEGRADED.equals(status);
            try (PreparedStatement insertRun = connection.prepareStatement(
                    "INSERT INTO retrieval_run (run_id, query_hash, status, degraded, failed_slot_id) "
                            + "VALUES (?, ?, ?, ?, ?)")) {
                insertRun.setString(1, runId);
                insertRun.setString(2, queryHash);
                insertRun.setString(3, status);
                insertRun.setBoolean(4, degraded);
                if (failedSlotId == null) {
                    insertRun.setNull(5, java.sql.Types.VARCHAR);
                } else {
                    insertRun.setString(5, failedSlotId);
                }
                insertRun.executeUpdate();
            }

            List<Selection> ordered = new ArrayList<>(selections);
            ordered.sort((a, b) -> {
                int byWeight = b.effectiveWeight().compareTo(a.effectiveWeight());
                if (byWeight != 0) {
                    return byWeight;
                }
                return Integer.compare(a.rankPosition(), b.rankPosition());
            });

            try (PreparedStatement insertSelection = connection.prepareStatement(
                    "INSERT INTO retrieval_selection "
                            + "(run_id, slot_id, effective_weight, tie_break, rank_position) "
                            + "VALUES (?, ?, ?, ?, ?)")) {
                int rank = 1;
                for (Selection selection : ordered) {
                    insertSelection.setString(1, runId);
                    insertSelection.setString(2, selection.slotId());
                    insertSelection.setBigDecimal(3, selection.effectiveWeight());
                    insertSelection.setString(4, selection.tieBreak());
                    insertSelection.setInt(5, rank++);
                    insertSelection.addBatch();
                }
                insertSelection.executeBatch();
            }

            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    /**
     * Atomically transitions a run from {@code expectedStatus} to
     * {@code newStatus}. Returns {@code true} only if this call performed the
     * transition; a concurrent writer that already moved the row wins.
     */
    public boolean transitionStatus(String runId, String expectedStatus, String newStatus)
            throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        Objects.requireNonNull(newStatus, "newStatus");
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE retrieval_run SET status = ? WHERE run_id = ? AND status = ?")) {
            update.setString(1, newStatus);
            update.setString(2, runId);
            update.setString(3, expectedStatus);
            return update.executeUpdate() == 1;
        }
    }

    /** Returns all selections for a run, in descending effective-weight order. */
    public List<Selection> findSelectionsByRunId(String runId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        List<Selection> result = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT slot_id, effective_weight, tie_break, rank_position "
                        + "FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, rank_position ASC")) {
            query.setString(1, runId);
            try (ResultSet rs = query.executeQuery()) {
                while (rs.next()) {
                    result.add(new Selection(
                            rs.getString("slot_id"),
                            rs.getBigDecimal("effective_weight"),
                            rs.getString("tie_break"),
                            rs.getInt("rank_position")));
                }
            }
        }
        return result;
    }

    /** Returns a stored run with its selections, or {@code null} if absent. */
    public RunRecord findRun(String runId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id, query_hash, status, degraded, failed_slot_id, created_at "
                        + "FROM retrieval_run WHERE run_id = ?")) {
            query.setString(1, runId);
            try (ResultSet rs = query.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Timestamp createdAt = rs.getTimestamp("created_at");
                return new RunRecord(
                        rs.getString("run_id"),
                        rs.getString("query_hash"),
                        rs.getString("status"),
                        rs.getBoolean("degraded"),
                        rs.getString("failed_slot_id"),
                        createdAt == null ? null : createdAt.toInstant(),
                        findSelectionsByRunId(runId));
            }
        }
    }

    /**
     * Purges runs older than the retention window. Selections are removed by
     * the ON DELETE CASCADE foreign key, so newer runs keep their referential
     * integrity. Returns the number of purged runs.
     */
    public int purgeOlderThan(Instant cutoff) throws SQLException {
        Objects.requireNonNull(cutoff, "cutoff");
        try (PreparedStatement delete = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE created_at < ?")) {
            delete.setTimestamp(1, Timestamp.from(cutoff));
            return delete.executeUpdate();
        }
    }
}
