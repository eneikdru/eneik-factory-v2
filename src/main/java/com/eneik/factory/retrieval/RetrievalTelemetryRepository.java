package com.eneik.factory.retrieval;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

/**
 * Persists retrieval decisions (selected slot ids, their effective weights and
 * the tie-break applied) so later calibration and A/B comparison have real
 * evidence to work from.
 *
 * <p>Implemented against plain JDBC ({@link DataSource}) so no additional
 * dependency is required beyond the JDBC driver already present at runtime.
 */
public class RetrievalTelemetryRepository {

    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_DEGRADED = "DEGRADED";

    private final DataSource dataSource;

    public RetrievalTelemetryRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Records a completed retrieval run together with its selections.
     *
     * @param runId      stable identifier of the retrieval run
     * @param queryHash  SHA-256 of the retrieval query
     * @param selections selections in the order they were produced
     * @return the recorded run id
     */
    public String recordRun(String runId, String queryHash, List<RetrievalSelection> selections) {
        return recordRunInternal(runId, queryHash, selections, STATUS_COMPLETED, null, null);
    }

    /**
     * Records a run in which at least one slot failed to load. The run is marked
     * degraded (not failed) and the failed slot id is stored with its reason.
     *
     * @param runId         stable identifier of the retrieval run
     * @param queryHash     SHA-256 of the retrieval query
     * @param selections    selections that were successfully produced
     * @param failedSlotId  the slot id that failed to load
     * @param failureReason human-readable failure reason
     * @return the recorded run id
     */
    public String recordDegradedRun(String runId,
                                    String queryHash,
                                    List<RetrievalSelection> selections,
                                    String failedSlotId,
                                    String failureReason) {
        if (failedSlotId == null || failedSlotId.isBlank()) {
            throw new IllegalArgumentException("failedSlotId must not be blank");
        }
        List<RetrievalSelection> all = new ArrayList<>(selections);
        all.add(RetrievalSelection.failed(failedSlotId, failureReason));
        String reason = "slot load failed: " + failedSlotId;
        return recordRunInternal(runId, queryHash, all, STATUS_DEGRADED, reason, failedSlotId);
    }

    private String recordRunInternal(String runId,
                                     String queryHash,
                                     List<RetrievalSelection> selections,
                                     String status,
                                     String degradedReason,
                                     String failedSlotId) {
        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                insertRun(connection, runId, queryHash, status, degradedReason, failedSlotId);
                insertSelections(connection, runId, selections);
                connection.commit();
                return runId;
            } catch (SQLException e) {
                connection.rollback();
                throw new RetrievalTelemetryException("failed to record retrieval run " + runId, e);
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to obtain connection for run " + runId, e);
        }
    }

    private void insertRun(Connection connection,
                           String runId,
                           String queryHash,
                           String status,
                           String degradedReason,
                           String failedSlotId) throws SQLException {
        String sql = "INSERT INTO retrieval_run "
                + "(run_id, query_hash, status, degraded_reason, failed_slot_id) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            statement.setString(2, queryHash);
            statement.setString(3, status);
            statement.setString(4, degradedReason);
            statement.setString(5, failedSlotId);
            statement.executeUpdate();
        }
    }

    private void insertSelections(Connection connection,
                                  String runId,
                                  List<RetrievalSelection> selections) throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(run_id, slot_id, tier, base_weight, effective_weight, tie_break, rank_position) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (RetrievalSelection selection : selections) {
                statement.setString(1, runId);
                statement.setString(2, selection.slotId());
                statement.setString(3, selection.tier());
                statement.setDouble(4, selection.baseWeight());
                statement.setDouble(5, selection.effectiveWeight());
                statement.setString(6, selection.tieBreak());
                statement.setInt(7, selection.rankPosition());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    /**
     * Returns all selections for a run, ordered by effective weight descending
     * and then by rank position ascending.
     */
    public List<RetrievalSelection> findSelectionsByRunId(String runId) {
        String sql = "SELECT slot_id, tier, base_weight, effective_weight, tie_break, "
                + "rank_position FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, rank_position ASC";
        List<RetrievalSelection> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    result.add(new RetrievalSelection(
                            resultSet.getString("slot_id"),
                            resultSet.getString("tier"),
                            resultSet.getDouble("base_weight"),
                            resultSet.getDouble("effective_weight"),
                            resultSet.getString("tie_break"),
                            resultSet.getInt("rank_position"),
                            true,
                            null));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to read selections for run " + runId, e);
        }
        return result;
    }

    /**
     * Purges runs older than the retention window. Selections are removed by the
     * ON DELETE CASCADE foreign key, so newer runs keep their referential integrity.
     *
     * @return number of purged runs
     */
    public int purgeOlderThan(Instant cutoff) {
        String sql = "DELETE FROM retrieval_run WHERE created_at < ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.from(cutoff));
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to purge retrieval runs", e);
        }
    }

    /**
     * Convenience overload: purge runs older than the given retention duration.
     */
    public int purgeOlderThan(Duration retention, Instant now) {
        return purgeOlderThan(now.minus(retention));
    }
}
