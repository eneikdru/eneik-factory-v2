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
 * <p>A retrieval run is written as one header row plus its selection rows inside a single
 * transaction: either the whole decision is recorded or nothing is. A run whose slot load
 * failed is recorded as {@code DEGRADED} with the failed slot id, never as {@code FAILED}.
 */
public class RetrievalTelemetryRepository {

    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_DEGRADED = "DEGRADED";
    public static final String STATUS_FAILED = "FAILED";

    private static final String INSERT_RUN =
            "INSERT INTO retrieval_run (run_id, query_text, status, degraded_reason, created_at) "
                    + "VALUES (?, ?, ?, ?, ?)";

    private static final String INSERT_SELECTION =
            "INSERT INTO retrieval_selection "
                    + "(run_id, slot_id, entity_id, effective_weight, tier, tie_break, rank_position, failed) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SELECT_BY_RUN =
            "SELECT slot_id, entity_id, effective_weight, tier, tie_break, rank_position, failed "
                    + "FROM retrieval_selection WHERE run_id = ? "
                    + "ORDER BY effective_weight DESC, rank_position ASC";

    private static final String PURGE_OLD_RUNS =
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
     * @param selections   selections in the order they were ranked
     * @param failedSlotId slot id whose load failed, or {@code null} when nothing failed
     * @param recordedAt   timestamp of the run, supplied by the caller for determinism
     */
    public void recordRun(
            String runId,
            String queryText,
            List<RetrievalSelection> selections,
            String failedSlotId,
            Instant recordedAt) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(queryText, "queryText");
        Objects.requireNonNull(selections, "selections");
        Objects.requireNonNull(recordedAt, "recordedAt");

        String status = failedSlotId == null ? STATUS_COMPLETED : STATUS_DEGRADED;
        String degradedReason = failedSlotId == null ? null : "slot load failed: " + failedSlotId;

        boolean previousAutoCommit;
        try {
            previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("cannot begin retrieval telemetry transaction", e);
        }

        try {
            insertRun(runId, queryText, status, degradedReason, recordedAt);
            int rank = 0;
            for (RetrievalSelection selection : selections) {
                insertSelection(runId, selection, rank++);
            }
            if (failedSlotId != null) {
                insertFailedSlotMarker(runId, failedSlotId, rank);
            }
            connection.commit();
        } catch (SQLException e) {
            rollbackQuietly();
            throw new RetrievalTelemetryException("cannot record retrieval run " + runId, e);
        } finally {
            restoreAutoCommit(previousAutoCommit);
        }
    }

    /** Returns all selections for a run, ordered by effective weight descending. */
    public List<RetrievalSelection> findByRunId(String runId) {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSelection> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_BY_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    result.add(new RetrievalSelection(
                            rs.getString("slot_id"),
                            rs.getString("entity_id"),
                            rs.getBigDecimal("effective_weight"),
                            rs.getString("tier"),
                            rs.getString("tie_break"),
                            rs.getInt("rank_position"),
                            rs.getBoolean("failed")));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("cannot read retrieval run " + runId, e);
        }
        return result;
    }

    /**
     * Purges runs older than the retention cutoff. Selections are removed by the
     * {@code ON DELETE CASCADE} foreign key, so newer runs keep referential integrity.
     *
     * @return number of purged runs
     */
    public int purgeOlderThan(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff");
        try (PreparedStatement statement = connection.prepareStatement(PURGE_OLD_RUNS)) {
            statement.setTimestamp(1, Timestamp.from(cutoff));
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("cannot purge retrieval runs before " + cutoff, e);
        }
    }

    private void insertRun(
            String runId, String queryText, String status, String degradedReason, Instant recordedAt)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_RUN)) {
            statement.setString(1, runId);
            statement.setString(2, queryText);
            statement.setString(3, status);
            statement.setString(4, degradedReason);
            statement.setTimestamp(5, Timestamp.from(recordedAt));
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, RetrievalSelection selection, int rank)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_SELECTION)) {
            statement.setString(1, runId);
            statement.setString(2, selection.slotId());
            statement.setString(3, selection.entityId());
            statement.setBigDecimal(4, selection.effectiveWeight());
            statement.setString(5, selection.tier());
            statement.setString(6, selection.tieBreak());
            statement.setInt(7, rank);
            statement.setBoolean(8, selection.failed());
            statement.executeUpdate();
        }
    }

    private void insertFailedSlotMarker(String runId, String failedSlotId, int rank)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_SELECTION)) {
            statement.setString(1, runId);
            statement.setString(2, failedSlotId);
            statement.setString(3, failedSlotId);
            statement.setBigDecimal(4, BigDecimal.ZERO);
            statement.setString(5, "UNKNOWN");
            statement.setString(6, "SLOT_LOAD_FAILED");
            statement.setInt(7, rank);
            statement.setBoolean(8, true);
            statement.executeUpdate();
        }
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
            // Connection state restoration must not mask a successful commit.
        }
    }
}
