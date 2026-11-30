package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Persists retrieval decisions for audit and later calibration.
 *
 * <p>Writes are idempotent: re-recording the same run and slot is a no-op, so a
 * retried write can never duplicate evidence (Engineering Invariants, idempotency).
 */
public class RetrievalTelemetryRepository {

    private static final String INSERT_RUN =
            "INSERT INTO retrieval_run (run_id, query_text, tie_break, degraded, failed_slot_id) "
                    + "VALUES (?, ?, ?, ?, ?) "
                    + "ON CONFLICT (run_id) DO NOTHING";

    private static final String INSERT_SELECTION =
            "INSERT INTO retrieval_selection (run_id, slot_id, entity_id, effective_weight, rank) "
                    + "VALUES (?, ?, ?, ?, ?) "
                    + "ON CONFLICT (run_id, slot_id) DO NOTHING";

    private static final String SELECT_BY_RUN =
            "SELECT slot_id, entity_id, effective_weight, rank FROM retrieval_selection "
                    + "WHERE run_id = ? ORDER BY effective_weight DESC, slot_id ASC";

    private static final String PURGE_OLDER_THAN =
            "DELETE FROM retrieval_run WHERE created_at < ?";

    private final Connection connection;

    public RetrievalTelemetryRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Records a completed retrieval run and its selections atomically.
     *
     * @param runId        identifier of the retrieval run
     * @param queryText    the query that produced the selections
     * @param tieBreak     the tie-break rule that was applied
     * @param selections   the selected slots with their effective weights
     * @param failedSlotId the slot whose load failed, or {@code null} when the run is healthy
     */
    public void recordRun(String runId,
                          String queryText,
                          String tieBreak,
                          List<RetrievalSelection> selections,
                          String failedSlotId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(queryText, "queryText");
        Objects.requireNonNull(tieBreak, "tieBreak");
        Objects.requireNonNull(selections, "selections");

        boolean degraded = failedSlotId != null;
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            try (PreparedStatement statement = connection.prepareStatement(INSERT_RUN)) {
                statement.setString(1, runId);
                statement.setString(2, queryText);
                statement.setString(3, tieBreak);
                statement.setBoolean(4, degraded);
                statement.setString(5, failedSlotId);
                statement.executeUpdate();
            }

            List<RetrievalSelection> ordered = new ArrayList<>(selections);
            ordered.sort(Comparator
                    .comparing(RetrievalSelection::effectiveWeight).reversed()
                    .thenComparing(RetrievalSelection::slotId));

            try (PreparedStatement statement = connection.prepareStatement(INSERT_SELECTION)) {
                int rank = 1;
                for (RetrievalSelection selection : ordered) {
                    statement.setString(1, runId);
                    statement.setString(2, selection.slotId());
                    statement.setString(3, selection.entityId());
                    statement.setBigDecimal(4, selection.effectiveWeight());
                    statement.setInt(5, rank++);
                    statement.addBatch();
                }
                statement.executeBatch();
            }

            connection.commit();
        } catch (SQLException failure) {
            connection.rollback();
            throw new RetrievalTelemetryException("Failed to record retrieval run " + runId, failure);
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    /** Returns all selections for a run, ordered by effective weight descending. */
    public List<RetrievalSelection> findByRunId(String runId) throws SQLException {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_BY_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new RetrievalSelection(
                            rows.getString("slot_id"),
                            rows.getString("entity_id"),
                            rows.getBigDecimal("effective_weight")));
                }
            }
        }
        return result;
    }

    /**
     * Purges runs older than the retention window. Selections are removed by the
     * foreign key's ON DELETE CASCADE, so newer runs keep their referential integrity.
     */
    public int purgeOlderThan(Instant cutoff) throws SQLException {
        Objects.requireNonNull(cutoff, "cutoff");
        try (PreparedStatement statement = connection.prepareStatement(PURGE_OLDER_THAN)) {
            statement.setTimestamp(1, Timestamp.from(cutoff));
            return statement.executeUpdate();
        }
    }

    /** Convenience overload used by callers that already hold a BigDecimal weight. */
    public void recordSelection(String runId, String slotId, String entityId, BigDecimal weight)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_SELECTION)) {
            statement.setString(1, runId);
            statement.setString(2, slotId);
            statement.setString(3, entityId);
            statement.setBigDecimal(4, weight);
            statement.setInt(5, 1);
            statement.executeUpdate();
        }
    }
}
