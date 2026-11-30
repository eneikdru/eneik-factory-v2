package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists retrieval decisions (run header + selected slots with their effective
 * weights and the tie-break applied) and enforces the retention window.
 *
 * <p>Invariants upheld here:
 * <ul>
 *   <li>Atomicity: a run and all of its selections are written in one transaction.</li>
 *   <li>Idempotency: re-writing the same run id is a no-op for the header and
 *       replaces nothing that already exists (selections are guarded by a unique
 *       (run_id, slot_id) constraint).</li>
 *   <li>Retention: purging deletes whole runs; selections follow via ON DELETE
 *       CASCADE, so newer runs are never orphaned.</li>
 * </ul>
 */
public final class RetrievalDecisionRepository {

    private final Connection connection;

    public RetrievalDecisionRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Writes a retrieval run and its selections atomically.
     *
     * @param run        the run header (status COMPLETED or DEGRADED)
     * @param selections the selected slots, in the order they were ranked
     */
    public void saveRun(RetrievalRunRecord run, List<RetrievalSelectionRecord> selections)
            throws SQLException {
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(selections, "selections");

        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            insertRunHeader(run);
            insertSelections(run.runId(), selections);
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    private void insertRunHeader(RetrievalRunRecord run) throws SQLException {
        String sql = "INSERT INTO retrieval_run "
                + "(run_id, query_text, tie_break, status, failed_slot_id) "
                + "VALUES (?, ?, ?, ?, ?) "
                + "ON CONFLICT (run_id) DO NOTHING";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, run.runId());
            ps.setString(2, run.queryText());
            ps.setString(3, run.tieBreak());
            ps.setString(4, run.status());
            ps.setString(5, run.failedSlotId());
            ps.executeUpdate();
        }
    }

    private void insertSelections(String runId, List<RetrievalSelectionRecord> selections)
            throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(run_id, slot_id, entity_id, effective_weight, rank_position) "
                + "VALUES (?, ?, ?, ?, ?) "
                + "ON CONFLICT (run_id, slot_id) DO NOTHING";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            int rank = 1;
            for (RetrievalSelectionRecord selection : selections) {
                ps.setString(1, runId);
                ps.setString(2, selection.slotId());
                ps.setString(3, selection.entityId());
                ps.setBigDecimal(4, selection.effectiveWeight());
                ps.setInt(5, rank++);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * Returns all selections for a run, ordered by effective weight descending
     * (ties broken by rank position).
     */
    public List<RetrievalSelectionRecord> findSelectionsByRunId(String runId) throws SQLException {
        String sql = "SELECT slot_id, entity_id, effective_weight "
                + "FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, rank_position ASC";
        List<RetrievalSelectionRecord> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new RetrievalSelectionRecord(
                            rs.getString("slot_id"),
                            rs.getString("entity_id"),
                            rs.getBigDecimal("effective_weight")));
                }
            }
        }
        return result;
    }

    /**
     * Purges runs older than the retention window. Selections are removed by the
     * ON DELETE CASCADE foreign key, so no newer run loses a referenced row.
     *
     * @return the number of run headers deleted
     */
    public int purgeOlderThan(Instant cutoff) throws SQLException {
        String sql = "DELETE FROM retrieval_run WHERE created_at < ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(cutoff));
            return ps.executeUpdate();
        }
    }

    /** Convenience overload: purge everything older than {@code window} from now. */
    public int purgeOlderThan(Duration window, Instant now) throws SQLException {
        return purgeOlderThan(now.minus(window));
    }

    /** Immutable run header. */
    public record RetrievalRunRecord(
            String runId,
            String queryText,
            String tieBreak,
            String status,
            String failedSlotId) {

        public static final String STATUS_COMPLETED = "COMPLETED";
        public static final String STATUS_DEGRADED = "DEGRADED";

        public RetrievalRunRecord {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(queryText, "queryText");
            Objects.requireNonNull(tieBreak, "tieBreak");
            Objects.requireNonNull(status, "status");
            if (!STATUS_COMPLETED.equals(status) && !STATUS_DEGRADED.equals(status)) {
                throw new IllegalArgumentException("unknown run status: " + status);
            }
            if (STATUS_DEGRADED.equals(status) && failedSlotId == null) {
                throw new IllegalArgumentException("degraded run requires a failed slot id");
            }
        }
    }

    /** Immutable selection row. */
    public record RetrievalSelectionRecord(
            String slotId,
            String entityId,
            BigDecimal effectiveWeight) {

        public RetrievalSelectionRecord {
            Objects.requireNonNull(slotId, "slotId");
            Objects.requireNonNull(entityId, "entityId");
            Objects.requireNonNull(effectiveWeight, "effectiveWeight");
            if (effectiveWeight.signum() < 0) {
                throw new IllegalArgumentException("effective weight must be non-negative");
            }
        }
    }
}
