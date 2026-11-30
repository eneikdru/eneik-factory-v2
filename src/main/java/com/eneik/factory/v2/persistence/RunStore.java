package com.eneik.factory.v2.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Durable store for orchestration runs and their stage-transition history.
 *
 * <p>Every mutation is a single atomic statement (or a single transaction) so a
 * crash mid-stage can never leave a half-written transition. Status changes are
 * guarded by compare-and-swap on the expected status, which prevents a
 * concurrent writer from resurrecting or duplicating finished work.</p>
 */
public class RunStore {

    private static final String INSERT_RUN =
            "INSERT INTO orchestration_run (run_id, status, current_stage, version, last_heartbeat_at) "
                    + "VALUES (?, ?, ?, 0, ?)";

    private static final String SELECT_RUN =
            "SELECT run_id, status, current_stage, last_success_stage, version, last_heartbeat_at "
                    + "FROM orchestration_run WHERE run_id = ?";

    private static final String SELECT_NEXT_SEQUENCE =
            "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM stage_transition WHERE run_id = ?";

    private static final String INSERT_TRANSITION =
            "INSERT INTO stage_transition (run_id, sequence_no, stage, outcome, duration_millis) "
                    + "VALUES (?, ?, ?, ?, ?)";

    private static final String CAS_UPDATE_RUN =
            "UPDATE orchestration_run SET status = ?, current_stage = ?, last_success_stage = ?, "
                    + "version = version + 1, updated_at = CURRENT_TIMESTAMP, last_heartbeat_at = ? "
                    + "WHERE run_id = ? AND status = ?";

    private static final String CAS_MARK_STALLED =
            "UPDATE orchestration_run SET status = 'STALLED', failure_reason = ?, "
                    + "version = version + 1, updated_at = CURRENT_TIMESTAMP "
                    + "WHERE run_id = ? AND status = 'RUNNING' AND last_heartbeat_at < ?";

    private static final String TOUCH_HEARTBEAT =
            "UPDATE orchestration_run SET last_heartbeat_at = ?, updated_at = CURRENT_TIMESTAMP "
                    + "WHERE run_id = ? AND status = 'RUNNING'";

    private final DataSource dataSource;

    public RunStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /** Creates a run in PENDING state. Idempotent: an existing run is left untouched. */
    public void createRun(String runId, Instant now) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(now, "now");
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(INSERT_RUN)) {
            statement.setString(1, runId);
            statement.setString(2, "PENDING");
            statement.setString(3, null);
            statement.setTimestamp(4, Timestamp.from(now));
            statement.executeUpdate();
        } catch (SQLException e) {
            if (!isUniqueViolation(e)) {
                throw new PersistenceException("Failed to create run " + runId, e);
            }
        }
    }

    public Optional<RunSnapshot> findRun(String runId) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(SELECT_RUN)) {
            statement.setString(1, runId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                Timestamp heartbeat = rs.getTimestamp(6);
                return Optional.of(new RunSnapshot(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getLong(5),
                        heartbeat == null ? null : heartbeat.toInstant()));
            }
        } catch (SQLException e) {
            throw new PersistenceException("Failed to load run " + runId, e);
        }
    }

    /**
     * Records a completed stage transition and advances the run in one transaction.
     *
     * @return true when the transition was persisted, false when the run was no
     *         longer in the expected status (compare-and-swap lost).
     */
    public boolean recordTransition(
            String runId,
            String expectedStatus,
            String stage,
            String outcome,
            Duration duration,
            Instant now) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(now, "now");

        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                int nextSequence;
                try (PreparedStatement seq = connection.prepareStatement(SELECT_NEXT_SEQUENCE)) {
                    seq.setString(1, runId);
                    try (ResultSet rs = seq.executeQuery()) {
                        rs.next();
                        nextSequence = rs.getInt(1);
                    }
                }

                String nextStatus = "SUCCEEDED".equals(outcome) ? "RUNNING" : "FAILED";
                String lastSuccess = "SUCCEEDED".equals(outcome) ? stage : null;

                int updated;
                try (PreparedStatement cas = connection.prepareStatement(CAS_UPDATE_RUN)) {
                    cas.setString(1, nextStatus);
                    cas.setString(2, stage);
                    cas.setString(3, lastSuccess);
                    cas.setTimestamp(4, Timestamp.from(now));
                    cas.setString(5, runId);
                    cas.setString(6, expectedStatus);
                    updated = cas.executeUpdate();
                }
                if (updated == 0) {
                    connection.rollback();
                    return false;
                }

                try (PreparedStatement insert = connection.prepareStatement(INSERT_TRANSITION)) {
                    insert.setString(1, runId);
                    insert.setInt(2, nextSequence);
                    insert.setString(3, stage);
                    insert.setString(4, outcome);
                    insert.setLong(5, duration.toMillis());
                    insert.executeUpdate();
                }

                connection.commit();
                return true;
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new PersistenceException("Failed to record transition for run " + runId, e);
        }
    }

    /** Refreshes the heartbeat of a running run. Returns false if the run is not RUNNING. */
    public boolean heartbeat(String runId, Instant now) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(TOUCH_HEARTBEAT)) {
            statement.setTimestamp(1, Timestamp.from(now));
            statement.setString(2, runId);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new PersistenceException("Failed to heartbeat run " + runId, e);
        }
    }

    /**
     * Marks a run STALLED when its last heartbeat is older than the timeout.
     * The guard lives inside the UPDATE so a concurrent completion cannot be
     * overwritten by the stall detector.
     */
    public boolean markStalled(String runId, Instant now, Duration timeout) {
        Instant cutoff = now.minus(timeout);
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(CAS_MARK_STALLED)) {
            statement.setString(1, "stall: no heartbeat since " + cutoff);
            statement.setString(2, runId);
            statement.setTimestamp(3, Timestamp.from(cutoff));
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new PersistenceException("Failed to mark run " + runId + " stalled", e);
        }
    }

    /** Returns the last successfully completed stage, used to resume a crashed run. */
    public Optional<String> lastSuccessfulStage(String runId) {
        return findRun(runId).map(RunSnapshot::lastSuccessStage).filter(Objects::nonNull);
    }

    private static boolean isUniqueViolation(SQLException e) {
        String state = e.getSQLState();
        return state != null && state.startsWith("23");
    }

    /** Immutable read model of a run row. */
    public static final class RunSnapshot {
        private final String runId;
        private final String status;
        private final String currentStage;
        private final String lastSuccessStage;
        private final long version;
        private final Instant lastHeartbeatAt;

        public RunSnapshot(
                String runId,
                String status,
                String currentStage,
                String lastSuccessStage,
                long version,
                Instant lastHeartbeatAt) {
            this.runId = runId;
            this.status = status;
            this.currentStage = currentStage;
            this.lastSuccessStage = lastSuccessStage;
            this.version = version;
            this.lastHeartbeatAt = lastHeartbeatAt;
        }

        public String runId() {
            return runId;
        }

        public String status() {
            return status;
        }

        public String currentStage() {
            return currentStage;
        }

        public String lastSuccessStage() {
            return lastSuccessStage;
        }

        public long version() {
            return version;
        }

        public Instant lastHeartbeatAt() {
            return lastHeartbeatAt;
        }
    }

    /** Unchecked wrapper for storage failures. */
    public static class PersistenceException extends RuntimeException {
        public PersistenceException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
