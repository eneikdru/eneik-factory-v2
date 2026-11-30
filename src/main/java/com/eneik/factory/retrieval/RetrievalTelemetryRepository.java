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
 * Persists retrieval decisions (selected slot ids, effective weights, tie-break)
 * so later calibration and A/B comparison have real evidence to work from.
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
     * @param runKey    stable identifier of the retrieval run
     * @param tieBreak  the tie-break rule that was applied (may be null)
     * @param selections selections in the order they were produced
     * @return the generated run id
     */
    public long recordRun(String runKey, String tieBreak, List<RetrievalSelection> selections) {
        return recordRunInternal(runKey, tieBreak, selections, STATUS_COMPLETED, null);
    }

    /**
     * Records a run in which at least one slot failed to load. The run is marked
     * degraded (not failed) and the failed slot id is stored with its reason.
     *
     * @param runKey         stable identifier of the retrieval run
     * @param tieBreak       the tie-break rule that was applied (may be null)
     * @param selections     selections that were successfully produced
     * @param failedSlotId   the slot id that failed to load
     * @param failureReason  human-readable failure reason
     * @return the generated run id
     */
    public long recordDegradedRun(String runKey,
                                  String tieBreak,
                                  List<RetrievalSelection> selections,
                                  String failedSlotId,
                                  String failureReason) {
        List<RetrievalSelection> all = new ArrayList<>(selections);
        all.add(RetrievalSelection.failed(failedSlotId, failureReason));
        String reason = "slot load failed: " + failedSlotId;
        return recordRunInternal(runKey, tieBreak, all, STATUS_DEGRADED, reason);
    }

    private long recordRunInternal(String runKey,
                                   String tieBreak,
                                   List<RetrievalSelection> selections,
                                   String status,
                                   String degradedReason) {
        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                long runId = insertRun(connection, runKey, status, tieBreak, degradedReason);
                insertSelections(connection, runId, selections);
                connection.commit();
                return runId;
            } catch (SQLException e) {
                connection.rollback();
                throw new RetrievalTelemetryException("failed to record retrieval run " + runKey, e);
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to obtain connection for run " + runKey, e);
        }
    }

    private long insertRun(Connection connection,
                           String runKey,
                           String status,
                           String tieBreak,
                           String degradedReason) throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_key, status, tie_break, degraded_reason) "
                + "VALUES (?, ?, ?, ?) RETURNING id";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runKey);
            statement.setString(2, status);
            statement.setString(3, tieBreak);
            statement.setString(4, degradedReason);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("insert into retrieval_run returned no id");
                }
                return resultSet.getLong(1);
            }
        }
    }

    private void insertSelections(Connection connection,
                                  long runId,
                                  List<RetrievalSelection> selections) throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(run_id, slot_id, effective_weight, selected, failure_reason) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (RetrievalSelection selection : selections) {
                statement.setLong(1, runId);
                statement.setString(2, selection.slotId());
                statement.setDouble(3, selection.effectiveWeight());
                statement.setBoolean(4, selection.selected());
                statement.setString(5, selection.failureReason());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    /**
     * Returns the run's tie-break rule, or throws when the run does not exist.
     *
     * @throws RetrievalRunNotFoundException when no run with the given id exists
     */
    public String findTieBreakByRunId(long runId) {
        String sql = "SELECT tie_break FROM retrieval_run WHERE id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new RetrievalRunNotFoundException(runId);
                }
                return resultSet.getString("tie_break");
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to read run " + runId, e);
        }
    }

    /**
     * Returns the most recent runs, newest first, capped at {@code limit}.
     *
     * <p>The sort is stable: {@code created_at DESC, id DESC} guarantees a total
     * order even when two runs share a timestamp.
     */
    public List<RetrievalRunSummary> findRecentRuns(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        String sql = "SELECT id, run_key, status, tie_break, created_at "
                + "FROM retrieval_run ORDER BY created_at DESC, id DESC LIMIT ?";
        List<RetrievalRunSummary> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    Timestamp createdAt = resultSet.getTimestamp("created_at");
                    result.add(new RetrievalRunSummary(
                            resultSet.getLong("id"),
                            resultSet.getString("run_key"),
                            resultSet.getString("status"),
                            resultSet.getString("tie_break"),
                            createdAt == null ? null : createdAt.toInstant()));
                }
            }
        } catch (SQLException e) {
            throw new RetrievalTelemetryException("failed to read run history", e);
        }
        return result;
    }

    /**
     * Returns all selections for a run, ordered by effective weight descending.
     */
    public List<RetrievalSelection> findSelectionsByRunId(long runId) {
        String sql = "SELECT slot_id, effective_weight, selected, failure_reason "
                + "FROM retrieval_selection WHERE run_id = ? "
                + "ORDER BY effective_weight DESC, slot_id ASC";
        List<RetrievalSelection> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    result.add(new RetrievalSelection(
                            resultSet.getString("slot_id"),
                            resultSet.getDouble("effective_weight"),
                            resultSet.getBoolean("selected"),
                            resultSet.getString("failure_reason")));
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
