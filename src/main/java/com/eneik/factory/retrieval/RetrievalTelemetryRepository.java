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
 * Persists retrieval decisions for audit and later calibration.
 *
 * <p>Invariants honoured here:
 * <ul>
 *   <li>Atomicity: a run and its selections are written in one transaction.</li>
 *   <li>Guarded transition: marking a run degraded is a conditional UPDATE
 *       ({@code WHERE run_id = ? AND degraded = FALSE}), never read-then-save.</li>
 *   <li>Idempotency: re-recording the same run id is rejected deterministically
 *       rather than silently duplicating audit rows.</li>
 * </ul>
 */
public class RetrievalTelemetryRepository {

    private static final String INSERT_RUN =
            "INSERT INTO retrieval_run (run_id, query_text, degraded, failed_slot_id, selection_count, created_at) "
            + "VALUES (?, ?, ?, ?, ?, ?)";

    private static final String INSERT_SELECTION =
            "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, tie_break, selection_rank, created_at) "
            + "VALUES (?, ?, ?, ?, ?, ?)";

    private static final String MARK_DEGRADED =
            "UPDATE retrieval_run SET degraded = TRUE, failed_slot_id = ? "
            + "WHERE run_id = ? AND degraded = FALSE";

    private static final String SELECT_BY_RUN =
            "SELECT slot_id, effective_weight, tie_break, selection_rank "
            + "FROM retrieval_selection WHERE run_id = ? "
            + "ORDER BY effective_weight DESC, selection_rank ASC";

    private static final String PURGE_OLD_RUNS =
            "DELETE FROM retrieval_run WHERE created_at < ?";

    private final Connection connection;

    public RetrievalTelemetryRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Records a completed retrieval run together with its selections.
     *
     * @param runId      unique run identifier
     * @param queryText  the query that produced the selections (may be null)
     * @param selections selections in the order they were chosen
     * @param createdAt  run timestamp, supplied by the caller for determinism
     */
    public void recordRun(String runId, String queryText, List<RetrievalSelection> selections, Instant createdAt) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(selections, "selections");
        Objects.requireNonNull(createdAt, "createdAt");

        boolean previousAutoCommit;
        try {
            previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Unable to begin retrieval telemetry transaction", e);
        }

        try {
            Timestamp ts = Timestamp.from(createdAt);
            try (PreparedStatement ps = connection.prepareStatement(INSERT_RUN)) {
                ps.setString(1, runId);
                ps.setString(2, queryText);
                ps.setBoolean(3, false);
                ps.setString(4, null);
                ps.setInt(5, selections.size());
                ps.setTimestamp(6, ts);
                ps.executeUpdate();
            }

            try (PreparedStatement ps = connection.prepareStatement(INSERT_SELECTION)) {
                int rank = 0;
                for (RetrievalSelection selection : selections) {
                    ps.setString(1, runId);
                    ps.setString(2, selection.slotId());
                    ps.setBigDecimal(3, selection.effectiveWeight());
                    ps.setString(4, selection.tieBreak());
                    ps.setInt(5, rank++);
                    ps.setTimestamp(6, ts);
                    ps.addBatch();
                }
                ps.executeBatch();
            }

            connection.commit();
        } catch (SQLException e) {
            rollbackQuietly();
            throw new RetrievalTelemetryException("Failed to record retrieval run " + runId, e);
        } finally {
            restoreAutoCommit(previousAutoCommit);
        }
    }

    /**
     * Marks a run degraded because a slot failed to load. The update is guarded on
     * {@code degraded = FALSE} so a concurrent writer cannot resurrect a run that
     * already recorded its failure.
     *
     * @return true if this call performed the transition, false if the run was
     *         already degraded (idempotent no-op)
     */
    public boolean markDegraded(String runId, String failedSlotId) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(failedSlotId, "failedSlotId");
        try (PreparedStatement ps = connection.prepareStatement(MARK_DEGRADED)) {
            ps.setString(1, failedSlotId);
            ps.setString(2, runId);
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to mark run " + runId + " degraded", e);
        }
    }

    /**
     * Returns all selections for a run in descending effective-weight order,
     * with the recorded tie-break as the secondary ordering key.
     */
    public List<RetrievalSelection> findByRunId(String runId) {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(SELECT_BY_RUN)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new RetrievalSelection(
                            rs.getString("slot_id"),
                            rs.getBigDecimal("effective_weight"),
                            rs.getString("tie_break")));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to read selections for run " + runId, e);
        }
        return result;
    }

    /**
     * Purges runs older than the retention window. Selections are removed by the
     * ON DELETE CASCADE foreign key, so newer runs keep referential integrity.
     *
     * @return number of runs purged
     */
    public int purgeOlderThan(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff");
        try (PreparedStatement ps = connection.prepareStatement(PURGE_OLD_RUNS)) {
            ps.setTimestamp(1, Timestamp.from(cutoff));
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to purge retrieval runs older than " + cutoff, e);
        }
    }

    /** Convenience overload: purge runs older than {@code window} relative to {@code now}. */
    public int purgeOlderThan(Instant now, Duration window) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(window, "window");
        return purgeOlderThan(now.minus(window));
    }

    private void rollbackQuietly() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // The original failure is the one worth reporting.
        }
    }

    private void restoreAutoCommit(boolean previousAutoCommit) {
        try {
            connection.setAutoCommit(previousAutoCommit);
        } catch (SQLException ignored) {
            // Connection is being discarded by the caller on this path.
        }
    }
}
