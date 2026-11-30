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
 * Persists retrieval decisions (selected slot ids, effective weights, tie-break)
 * so that later calibration and A/B comparison have real evidence to work from.
 *
 * <p>Contract notes:
 * <ul>
 *   <li>A run is written once, together with all of its selections, in a single
 *       transaction (atomicity invariant).</li>
 *   <li>A failed slot load marks the run {@code degraded} and records the failed
 *       slot id; the run is never marked failed for a single slot load error.</li>
 *   <li>Selections for a run are returned in descending effective-weight order,
 *       with the stored rank position as the deterministic tie-break.</li>
 *   <li>Retention purge deletes whole runs older than the window; selections are
 *       removed by the FK cascade, so newer runs keep referential integrity.</li>
 * </ul>
 */
public class RetrievalTelemetryRepository {

    private final Connection connection;

    public RetrievalTelemetryRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Records a completed retrieval run and its selections atomically.
     *
     * @param runId          unique run identifier
     * @param queryText      the query that produced the run (may be null)
     * @param selections     selections in the order the selector produced them
     * @param failedSlotId   slot id whose load failed, or {@code null} if none failed
     */
    public void recordRun(String runId,
                          String queryText,
                          List<RetrievalSelection> selections,
                          String failedSlotId) throws RetrievalTelemetryException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(selections, "selections");
        boolean degraded = failedSlotId != null;

        try {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                insertRun(runId, queryText, degraded, failedSlotId);
                int rank = 0;
                for (RetrievalSelection selection : selections) {
                    insertSelection(runId, selection, rank++);
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to record retrieval run " + runId, e);
        }
    }

    /**
     * Returns all selections for a run, ordered by descending effective weight
     * and then by the stored rank position.
     */
    public List<RetrievalSelection> findSelectionsByRunId(String runId)
            throws RetrievalTelemetryException {
        Objects.requireNonNull(runId, "runId");
        String sql = "SELECT slot_id, entity_id, effective_weight, tie_break "
                + "FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, rank_position ASC";
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    result.add(new RetrievalSelection(
                            rs.getString("slot_id"),
                            rs.getString("entity_id"),
                            rs.getBigDecimal("effective_weight"),
                            rs.getString("tie_break")));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException(
                    "Failed to read selections for run " + runId, e);
        }
        return result;
    }

    /**
     * Purges runs older than the retention window. Selections are removed by the
     * foreign-key cascade, so newer runs are never left with dangling references.
     *
     * @return number of runs purged
     */
    public int purgeOlderThan(Instant cutoff) throws RetrievalTelemetryException {
        Objects.requireNonNull(cutoff, "cutoff");
        String sql = "DELETE FROM retrieval_run WHERE created_at < ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.from(cutoff));
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("Failed to purge retrieval runs", e);
        }
    }

    /** Convenience overload: purge runs older than {@code window} relative to {@code now}. */
    public int purgeOlderThan(Instant now, Duration window) throws RetrievalTelemetryException {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(window, "window");
        return purgeOlderThan(now.minus(window));
    }

    private void insertRun(String runId, String queryText, boolean degraded, String failedSlotId)
            throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_id, query_text, degraded, failed_slot_id) "
                + "VALUES (?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            statement.setString(2, queryText);
            statement.setBoolean(3, degraded);
            statement.setString(4, failedSlotId);
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, RetrievalSelection selection, int rank)
            throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(run_id, slot_id, entity_id, effective_weight, tie_break, rank_position) "
                + "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            statement.setString(2, selection.slotId());
            statement.setString(3, selection.entityId());
            statement.setBigDecimal(4, selection.effectiveWeight());
            statement.setString(5, selection.tieBreak());
            statement.setInt(6, rank);
            statement.executeUpdate();
        }
    }
}
