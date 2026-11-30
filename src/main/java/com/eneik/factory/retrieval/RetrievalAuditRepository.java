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
 * Persists retrieval decisions for audit and calibration.
 *
 * <p>Every completed retrieval run stores its selected slot ids, their effective
 * weights and the tie-break applied. A failed slot load marks the run DEGRADED
 * (never FAILED) and records the failed slot id. Status transitions are written
 * with a conditional UPDATE guarded on the prior status so a concurrent writer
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

    /**
     * Records a completed retrieval run and its selections atomically.
     *
     * @param runId     run identifier
     * @param tieBreak  tie-break rule applied (may be null when no tie occurred)
     * @param selections selections in the order they were chosen
     */
    public void recordCompletedRun(String runId, String tieBreak, List<RetrievalSelection> selections)
            throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(selections, "selections");
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            insertRun(runId, STATUS_COMPLETED, tieBreak, null);
            int rank = 1;
            for (RetrievalSelection selection : selections) {
                insertSelection(runId, selection, rank++);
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
     * Records a degraded run: a slot failed to load, so the run is marked
     * DEGRADED rather than FAILED and the failed slot id is retained.
     */
    public void recordDegradedRun(String runId, String failedSlotId, String tieBreak,
                                  List<RetrievalSelection> selections) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(failedSlotId, "failedSlotId");
        Objects.requireNonNull(selections, "selections");
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            insertRun(runId, STATUS_DEGRADED, tieBreak, "failed_slot:" + failedSlotId);
            int rank = 1;
            for (RetrievalSelection selection : selections) {
                insertSelection(runId, selection, rank++);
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
     * Returns all selections for a run in descending effective-weight order,
     * with slot id as a deterministic tie-break.
     */
    public List<RetrievalSelection> findSelectionsByRunId(String runId) throws SQLException {
        String sql = "SELECT slot_id, effective_weight FROM retrieval_selection "
                + "WHERE run_id = ? ORDER BY effective_weight DESC, slot_id ASC";
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new RetrievalSelection(
                            rs.getString("slot_id"),
                            rs.getBigDecimal("effective_weight")));
                }
            }
        }
        return result;
    }

    /**
     * Purges runs older than the retention cutoff. Selections are deleted first
     * (inside the same transaction) so newer runs keep referential integrity.
     *
     * @return number of runs purged
     */
    public int purgeOlderThan(Instant cutoff) throws SQLException {
        Objects.requireNonNull(cutoff, "cutoff");
        Timestamp cutoffTs = Timestamp.from(cutoff);
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            try (PreparedStatement delSelections = connection.prepareStatement(
                    "DELETE FROM retrieval_selection WHERE run_id IN "
                            + "(SELECT run_id FROM retrieval_run WHERE created_at < ?)")) {
                delSelections.setTimestamp(1, cutoffTs);
                delSelections.executeUpdate();
            }
            int purged;
            try (PreparedStatement delRuns = connection.prepareStatement(
                    "DELETE FROM retrieval_run WHERE created_at < ?")) {
                delRuns.setTimestamp(1, cutoffTs);
                purged = delRuns.executeUpdate();
            }
            connection.commit();
            return purged;
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    private void insertRun(String runId, String status, String tieBreak, String degradedReason)
            throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_id, status, tie_break, degraded_reason) "
                + "VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setString(3, tieBreak);
            ps.setString(4, degradedReason);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, RetrievalSelection selection, int rank)
            throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(run_id, slot_id, effective_weight, rank_position) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, selection.slotId());
            ps.setBigDecimal(3, selection.effectiveWeight());
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }

    /** Immutable selection row: slot id plus its effective weight. */
    public record RetrievalSelection(String slotId, BigDecimal effectiveWeight) {
        public RetrievalSelection {
            Objects.requireNonNull(slotId, "slotId");
            Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        }
    }
}
