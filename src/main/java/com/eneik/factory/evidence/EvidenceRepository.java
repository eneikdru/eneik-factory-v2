package com.eneik.factory.evidence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * JDBC persistence for the evidence baseline: configuration windows, pool
 * dispatch attempts and Shadow A/B arm outcomes.
 *
 * <p>All writes are idempotent on their natural key (re-inserting the same
 * attempt or arm outcome is a no-op) and every state transition is expressed as
 * a single conditional {@code UPDATE ... WHERE ... AND outcome = ?} so a
 * concurrent writer cannot resurrect an already-terminal attempt.</p>
 */
public final class EvidenceRepository {

    private static final String INSERT_WINDOW =
            "INSERT INTO evidence_configuration_window (config_version, opened_at, closed_at) "
                    + "VALUES (?, ?, ?) ON CONFLICT (config_version) DO NOTHING";

    private static final String CLOSE_WINDOW =
            "UPDATE evidence_configuration_window SET closed_at = ? "
                    + "WHERE config_version = ? AND closed_at IS NULL";

    private static final String INSERT_ATTEMPT =
            "INSERT INTO evidence_dispatch_attempt (attempt_id, task_identity, worker_id, "
                    + "config_version, attempt_no, started_at, finished_at, duration_millis, outcome) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (attempt_id) DO NOTHING";

    private static final String FINISH_ATTEMPT =
            "UPDATE evidence_dispatch_attempt SET finished_at = ?, duration_millis = ?, outcome = ? "
                    + "WHERE attempt_id = ? AND outcome = ?";

    private static final String INSERT_AB_ARM =
            "INSERT INTO evidence_ab_arm_outcome (correlation_id, arm, attempt_id, task_input_ref, "
                    + "outcome, recorded_at) VALUES (?, ?, ?, ?, ?, ?) "
                    + "ON CONFLICT (correlation_id, arm) DO NOTHING";

    private static final String SELECT_ATTEMPT =
            "SELECT attempt_id, task_identity, worker_id, config_version, attempt_no, "
                    + "started_at, finished_at, duration_millis, outcome "
                    + "FROM evidence_dispatch_attempt WHERE attempt_id = ?";

    private static final String SELECT_ATTEMPTS_FOR_TASK =
            "SELECT attempt_id, task_identity, worker_id, config_version, attempt_no, "
                    + "started_at, finished_at, duration_millis, outcome "
                    + "FROM evidence_dispatch_attempt WHERE task_identity = ? "
                    + "ORDER BY attempt_no";

    private static final String SELECT_AB_ARMS =
            "SELECT correlation_id, arm, attempt_id, outcome "
                    + "FROM evidence_ab_arm_outcome WHERE correlation_id = ? ORDER BY arm";

    private final Connection connection;

    public EvidenceRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /** Opens a configuration window; idempotent on {@code configVersion}. */
    public void openWindow(String configVersion, Instant openedAt) throws SQLException {
        Objects.requireNonNull(configVersion, "configVersion");
        Objects.requireNonNull(openedAt, "openedAt");
        try (PreparedStatement ps = connection.prepareStatement(INSERT_WINDOW)) {
            ps.setString(1, configVersion);
            ps.setTimestamp(2, Timestamp.from(openedAt));
            ps.setTimestamp(3, null);
            ps.executeUpdate();
        }
    }

    /**
     * Closes a configuration window. Returns true only for the caller that
     * actually performed the transition; a second close is a no-op.
     */
    public boolean closeWindow(String configVersion, Instant closedAt) throws SQLException {
        Objects.requireNonNull(configVersion, "configVersion");
        Objects.requireNonNull(closedAt, "closedAt");
        try (PreparedStatement ps = connection.prepareStatement(CLOSE_WINDOW)) {
            ps.setTimestamp(1, Timestamp.from(closedAt));
            ps.setString(2, configVersion);
            return ps.executeUpdate() == 1;
        }
    }

    /** Records a dispatch attempt; idempotent on {@code attemptId}. */
    public void recordAttempt(DispatchAttempt attempt) throws SQLException {
        Objects.requireNonNull(attempt, "attempt");
        try (PreparedStatement ps = connection.prepareStatement(INSERT_ATTEMPT)) {
            ps.setString(1, attempt.attemptId());
            ps.setString(2, attempt.taskIdentity());
            ps.setString(3, attempt.workerId());
            ps.setString(4, attempt.configVersion());
            ps.setInt(5, attempt.attemptNo());
            ps.setTimestamp(6, Timestamp.from(attempt.startedAt()));
            ps.setTimestamp(7, attempt.finishedAt() == null ? null : Timestamp.from(attempt.finishedAt()));
            if (attempt.durationMillis() == null) {
                ps.setNull(8, java.sql.Types.BIGINT);
            } else {
                ps.setLong(8, attempt.durationMillis());
            }
            ps.setString(9, attempt.outcome().name());
            ps.executeUpdate();
        }
    }

    /**
     * Atomically moves an attempt from {@code expected} to {@code target}.
     * Returns true only when this call performed the transition.
     */
    public boolean finishAttempt(
            String attemptId,
            DispatchAttempt.Outcome expected,
            DispatchAttempt.Outcome target,
            Instant finishedAt,
            Long durationMillis) throws SQLException {
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(finishedAt, "finishedAt");
        try (PreparedStatement ps = connection.prepareStatement(FINISH_ATTEMPT)) {
            ps.setTimestamp(1, Timestamp.from(finishedAt));
            if (durationMillis == null) {
                ps.setNull(2, java.sql.Types.BIGINT);
            } else {
                ps.setLong(2, durationMillis);
            }
            ps.setString(3, target.name());
            ps.setString(4, attemptId);
            ps.setString(5, expected.name());
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Records one arm of a Shadow A/B run. Both arms must be recorded with the
     * same {@code correlationId} and the same {@code taskInputRef}; idempotent
     * on {@code (correlationId, arm)}.
     */
    public void recordAbArm(
            String correlationId,
            AbArmOutcome.Arm arm,
            String attemptId,
            String taskInputRef,
            DispatchAttempt.Outcome outcome,
            Instant recordedAt) throws SQLException {
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(arm, "arm");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(taskInputRef, "taskInputRef");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(recordedAt, "recordedAt");
        if (outcome == DispatchAttempt.Outcome.REQUEUED) {
            throw new IllegalArgumentException("an A/B arm outcome must be terminal, was REQUEUED");
        }
        try (PreparedStatement ps = connection.prepareStatement(INSERT_AB_ARM)) {
            ps.setString(1, correlationId);
            ps.setString(2, arm.name());
            ps.setString(3, attemptId);
            ps.setString(4, taskInputRef);
            ps.setString(5, outcome.name());
            ps.setTimestamp(6, Timestamp.from(recordedAt));
            ps.executeUpdate();
        }
    }

    public Optional<DispatchAttempt> findAttempt(String attemptId) throws SQLException {
        Objects.requireNonNull(attemptId, "attemptId");
        try (PreparedStatement ps = connection.prepareStatement(SELECT_ATTEMPT)) {
            ps.setString(1, attemptId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAttempt(rs)) : Optional.empty();
            }
        }
    }

    /** All attempts for one task identity, ordered by attempt number. */
    public List<DispatchAttempt> findAttemptsForTask(String taskIdentity) throws SQLException {
        Objects.requireNonNull(taskIdentity, "taskIdentity");
        List<DispatchAttempt> attempts = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(SELECT_ATTEMPTS_FOR_TASK)) {
            ps.setString(1, taskIdentity);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    attempts.add(mapAttempt(rs));
                }
            }
        }
        return attempts;
    }

    /** Both arm outcomes of one Shadow A/B run, ordered by arm. */
    public List<AbArmOutcome> findAbArms(String correlationId) throws SQLException {
        Objects.requireNonNull(correlationId, "correlationId");
        List<AbArmOutcome> arms = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(SELECT_AB_ARMS)) {
            ps.setString(1, correlationId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    arms.add(new AbArmOutcome(
                            rs.getString("correlation_id"),
                            AbArmOutcome.Arm.valueOf(rs.getString("arm")),
                            rs.getString("attempt_id"),
                            DispatchAttempt.Outcome.valueOf(rs.getString("outcome"))));
                }
            }
        }
        return arms;
    }

    /**
     * Calibration read: dispatch attempts belonging to a complete (closed)
     * configuration window only.
     */
    public List<DispatchAttempt> findCompleteWindowDispatches(String configVersion) throws SQLException {
        Objects.requireNonNull(configVersion, "configVersion");
        List<DispatchAttempt> attempts = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(EvidenceQuery.COMPLETE_WINDOW_DISPATCHES)) {
            ps.setString(1, configVersion);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    attempts.add(mapAttempt(rs));
                }
            }
        }
        return attempts;
    }

    private static DispatchAttempt mapAttempt(ResultSet rs) throws SQLException {
        Timestamp finished = rs.getTimestamp("finished_at");
        long duration = rs.getLong("duration_millis");
        Long durationMillis = rs.wasNull() ? null : duration;
        return new DispatchAttempt(
                rs.getString("attempt_id"),
                rs.getString("task_identity"),
                rs.getString("worker_id"),
                rs.getString("config_version"),
                rs.getInt("attempt_no"),
                rs.getTimestamp("started_at").toInstant(),
                finished == null ? null : finished.toInstant(),
                durationMillis,
                DispatchAttempt.Outcome.valueOf(rs.getString("outcome")));
    }
}
