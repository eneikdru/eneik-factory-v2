package com.eneik.factory.runs;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/**
 * JDBC persistence for run and stage-transition history.
 *
 * <p>All writes that depend on the current run status are expressed as
 * compare-and-swap statements ({@code UPDATE ... WHERE id = ? AND status = ?})
 * so a concurrent writer can never silently resurrect or duplicate work.
 */
public class RunHistoryRepository {

    private final DataSource dataSource;

    public RunHistoryRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /** Inserts a new run in {@link RunStatus#RUNNING}. */
    public void insertRun(UUID runId, Instant now) {
        String sql = "INSERT INTO run (id, status, current_stage, last_heartbeat, failure_reason, "
                + "created_at, updated_at, version) VALUES (?, ?, NULL, ?, NULL, ?, ?, 0)";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, runId);
            statement.setString(2, RunStatus.RUNNING.name());
            statement.setObject(3, toOffset(now));
            statement.setObject(4, toOffset(now));
            statement.setObject(5, toOffset(now));
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to insert run " + runId, e);
        }
    }

    public Optional<RunRecord> findRun(UUID runId) {
        String sql = "SELECT id, status, current_stage, last_heartbeat, failure_reason, "
                + "created_at, updated_at, version FROM run WHERE id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, runId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapRun(rs));
            }
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to load run " + runId, e);
        }
    }

    /**
     * Atomically records a stage transition and advances the run's current stage.
     *
     * <p>The run row is updated first with compare-and-swap on the expected status;
     * if zero rows match, the run is no longer in the expected state and the whole
     * operation is rejected. The transition insert then runs in the same transaction,
     * so either both effects are visible or neither is.
     *
     * @return the persisted transition
     * @throws RunHistoryException if the run is not in {@code expectedStatus} or the
     *                             stage was already recorded for this run
     */
    public StageTransition recordTransition(
            UUID runId,
            String stage,
            StageOutcome outcome,
            long durationMillis,
            RunStatus expectedStatus,
            Instant now) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        Objects.requireNonNull(now, "now");
        if (durationMillis < 0) {
            throw new IllegalArgumentException("durationMillis must be >= 0");
        }

        String updateRun = "UPDATE run SET current_stage = ?, last_heartbeat = ?, updated_at = ?, "
                + "version = version + 1 WHERE id = ? AND status = ?";
        String insertTransition = "INSERT INTO stage_transition "
                + "(id, run_id, stage, outcome, duration_millis, recorded_at) VALUES (?, ?, ?, ?, ?, ?)";

        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement statement = connection.prepareStatement(updateRun)) {
                    statement.setString(1, stage);
                    statement.setObject(2, toOffset(now));
                    statement.setObject(3, toOffset(now));
                    statement.setObject(4, runId);
                    statement.setString(5, expectedStatus.name());
                    updated = statement.executeUpdate();
                }
                if (updated != 1) {
                    connection.rollback();
                    throw new RunHistoryException(
                            "Run " + runId + " is not in expected status " + expectedStatus);
                }

                long transitionId = nextTransitionId(connection);
                try (PreparedStatement statement = connection.prepareStatement(insertTransition)) {
                    statement.setLong(1, transitionId);
                    statement.setObject(2, runId);
                    statement.setString(3, stage);
                    statement.setString(4, outcome.name());
                    statement.setLong(5, durationMillis);
                    statement.setObject(6, toOffset(now));
                    statement.executeUpdate();
                }
                connection.commit();
                return new StageTransition(transitionId, runId, stage, outcome, durationMillis, now);
            } catch (SQLException e) {
                connection.rollback();
                throw new RunHistoryException(
                        "Failed to record transition for run " + runId + " stage " + stage, e);
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to record transition for run " + runId, e);
        }
    }

    /**
     * Marks a run as failed with a stall reason, guarded by compare-and-swap on
     * {@link RunStatus#RUNNING} so a run that already finished is never overwritten.
     *
     * @return true if this call performed the transition
     */
    public boolean markFailedIfRunning(UUID runId, String reason, Instant now) {
        String sql = "UPDATE run SET status = ?, failure_reason = ?, updated_at = ?, "
                + "version = version + 1 WHERE id = ? AND status = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, RunStatus.FAILED.name());
            statement.setString(2, reason);
            statement.setObject(3, toOffset(now));
            statement.setObject(4, runId);
            statement.setString(5, RunStatus.RUNNING.name());
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to mark run " + runId + " failed", e);
        }
    }

    /** Marks a run completed, guarded by compare-and-swap on {@link RunStatus#RUNNING}. */
    public boolean markCompletedIfRunning(UUID runId, Instant now) {
        String sql = "UPDATE run SET status = ?, updated_at = ?, version = version + 1 "
                + "WHERE id = ? AND status = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, RunStatus.COMPLETED.name());
            statement.setObject(2, toOffset(now));
            statement.setObject(3, runId);
            statement.setString(4, RunStatus.RUNNING.name());
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to mark run " + runId + " completed", e);
        }
    }

    /** Returns the last successfully recorded stage for a run, if any. */
    public Optional<String> lastSuccessfulStage(UUID runId) {
        String sql = "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = ? "
                + "ORDER BY recorded_at DESC, id DESC LIMIT 1";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, runId);
            statement.setString(2, StageOutcome.SUCCEEDED.name());
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to read last successful stage for " + runId, e);
        }
    }

    /** Returns all transitions for a run in recorded order. */
    public List<StageTransition> transitions(UUID runId) {
        String sql = "SELECT id, run_id, stage, outcome, duration_millis, recorded_at "
                + "FROM stage_transition WHERE run_id = ? ORDER BY recorded_at ASC, id ASC";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, runId);
            try (ResultSet rs = statement.executeQuery()) {
                List<StageTransition> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(new StageTransition(
                            rs.getLong("id"),
                            rs.getObject("run_id", UUID.class),
                            rs.getString("stage"),
                            StageOutcome.valueOf(rs.getString("outcome")),
                            rs.getLong("duration_millis"),
                            rs.getObject("recorded_at", OffsetDateTime.class).toInstant()));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to read transitions for " + runId, e);
        }
    }

    /** Returns ids of runs still RUNNING whose heartbeat is older than {@code threshold}. */
    public List<UUID> findStalledRuns(Instant threshold) {
        String sql = "SELECT id FROM run WHERE status = ? AND last_heartbeat < ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, RunStatus.RUNNING.name());
            statement.setObject(2, toOffset(threshold));
            try (ResultSet rs = statement.executeQuery()) {
                List<UUID> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(rs.getObject(1, UUID.class));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new RunHistoryException("Failed to query stalled runs", e);
        }
    }

    private static long nextTransitionId(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COALESCE(MAX(id), 0) + 1 FROM stage_transition");
             ResultSet rs = statement.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static RunRecord mapRun(ResultSet rs) throws SQLException {
        return new RunRecord(
                rs.getObject("id", UUID.class),
                RunStatus.valueOf(rs.getString("status")),
                rs.getString("current_stage"),
                rs.getObject("last_heartbeat", OffsetDateTime.class).toInstant(),
                rs.getString("failure_reason"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                rs.getLong("version"));
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
