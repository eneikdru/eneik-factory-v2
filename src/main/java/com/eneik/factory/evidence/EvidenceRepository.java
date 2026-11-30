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

/**
 * Storage layer for the measurement-evidence baseline.
 *
 * <p>Persists {@link DispatchAttempt} and {@link AbArmOutcome} records into the
 * tables created by the evidence baseline migration. The repository owns no
 * schema of its own: it is a pure mapping from the immutable value types onto
 * the already-shipped tables, so the logical meaning of a record is independent
 * of its physical storage format.</p>
 *
 * <p>All writes are idempotent on their natural key ({@code attempt_id} for a
 * dispatch attempt, {@code (correlation_id, arm)} for an A/B arm outcome), so a
 * retried write after a transient failure cannot duplicate evidence.</p>
 */
public class EvidenceRepository {

    private static final String INSERT_DISPATCH_ATTEMPT =
            "INSERT INTO evidence_dispatch_attempt "
                    + "(attempt_id, task_identity, worker_id, config_version, attempt_no, "
                    + " started_at, finished_at, duration_millis, outcome) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "ON CONFLICT (attempt_id) DO NOTHING";

    private static final String INSERT_AB_ARM_OUTCOME =
            "INSERT INTO evidence_ab_arm_outcome "
                    + "(correlation_id, arm, attempt_id, outcome) "
                    + "VALUES (?, ?, ?, ?) "
                    + "ON CONFLICT (correlation_id, arm) DO NOTHING";

    private static final String SELECT_ATTEMPTS_BY_TASK_IDENTITY =
            "SELECT attempt_id, task_identity, worker_id, config_version, attempt_no, "
                    + "       started_at, finished_at, duration_millis, outcome "
                    + "FROM evidence_dispatch_attempt "
                    + "WHERE task_identity = ? "
                    + "ORDER BY attempt_no ASC";

    private static final String SELECT_AB_ARMS_BY_CORRELATION =
            "SELECT correlation_id, arm, attempt_id, outcome "
                    + "FROM evidence_ab_arm_outcome "
                    + "WHERE correlation_id = ? "
                    + "ORDER BY arm ASC";

    /**
     * Returns only attempts whose configuration window is complete, i.e. the
     * configuration version has at least one terminal (non-requeued) attempt and
     * no attempt of that version is still open. Incomplete windows are excluded
     * so calibration never scores a half-observed configuration.
     */
    private static final String SELECT_COMPLETE_WINDOW_ATTEMPTS =
            "SELECT a.attempt_id, a.task_identity, a.worker_id, a.config_version, a.attempt_no, "
                    + "       a.started_at, a.finished_at, a.duration_millis, a.outcome "
                    + "FROM evidence_dispatch_attempt a "
                    + "WHERE a.config_version IN ( "
                    + "    SELECT c.config_version FROM evidence_dispatch_attempt c "
                    + "    GROUP BY c.config_version "
                    + "    HAVING SUM(CASE WHEN c.outcome = 'REQUEUED' THEN 1 ELSE 0 END) = 0 "
                    + "       AND SUM(CASE WHEN c.outcome IN ('SUCCEEDED','FAILED') THEN 1 ELSE 0 END) > 0 "
                    + ") "
                    + "ORDER BY a.config_version ASC, a.attempt_no ASC";

    private final Connection connection;

    public EvidenceRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /**
     * Stores one dispatch attempt. Repeating the call with the same
     * {@code attemptId} is a no-op, which keeps the write idempotent.
     */
    public void saveDispatchAttempt(DispatchAttempt attempt) throws SQLException {
        Objects.requireNonNull(attempt, "attempt");
        try (PreparedStatement statement = connection.prepareStatement(INSERT_DISPATCH_ATTEMPT)) {
            statement.setString(1, attempt.attemptId());
            statement.setString(2, attempt.taskIdentity());
            statement.setString(3, attempt.workerId());
            statement.setString(4, attempt.configVersion());
            statement.setInt(5, attempt.attemptNo());
            statement.setTimestamp(6, Timestamp.from(attempt.startedAt()));
            statement.setTimestamp(7, attempt.finishedAt() == null
                    ? null
                    : Timestamp.from(attempt.finishedAt()));
            if (attempt.durationMillis() == null) {
                statement.setNull(8, java.sql.Types.BIGINT);
            } else {
                statement.setLong(8, attempt.durationMillis());
            }
            statement.setString(9, attempt.outcome().name());
            statement.executeUpdate();
        }
    }

    /**
     * Stores one arm of a Shadow A/B run. Both arms of the same run share the
     * {@code correlationId}, so a repeated write for the same arm is a no-op.
     */
    public void saveAbArmOutcome(AbArmOutcome outcome) throws SQLException {
        Objects.requireNonNull(outcome, "outcome");
        try (PreparedStatement statement = connection.prepareStatement(INSERT_AB_ARM_OUTCOME)) {
            statement.setString(1, outcome.correlationId());
            statement.setString(2, outcome.arm().name());
            statement.setString(3, outcome.attemptId());
            statement.setString(4, outcome.outcome().name());
            statement.executeUpdate();
        }
    }

    /**
     * Returns every attempt recorded for one task identity, ordered by attempt
     * number. A task requeued after a worker failure therefore yields both
     * attempts under the same identity.
     */
    public List<DispatchAttempt> findAttemptsByTaskIdentity(String taskIdentity) throws SQLException {
        Objects.requireNonNull(taskIdentity, "taskIdentity");
        List<DispatchAttempt> attempts = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_ATTEMPTS_BY_TASK_IDENTITY)) {
            statement.setString(1, taskIdentity);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    attempts.add(readDispatchAttempt(rows));
                }
            }
        }
        return attempts;
    }

    /** Returns both arms stored under one A/B correlation id. */
    public List<AbArmOutcome> findAbArmOutcomes(String correlationId) throws SQLException {
        Objects.requireNonNull(correlationId, "correlationId");
        List<AbArmOutcome> outcomes = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_AB_ARMS_BY_CORRELATION)) {
            statement.setString(1, correlationId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    outcomes.add(new AbArmOutcome(
                            rows.getString("correlation_id"),
                            AbArmOutcome.Arm.valueOf(rows.getString("arm")),
                            rows.getString("attempt_id"),
                            DispatchAttempt.Outcome.valueOf(rows.getString("outcome"))));
                }
            }
        }
        return outcomes;
    }

    /**
     * Returns the historical evidence a calibration cycle may score: attempts
     * belonging to a complete configuration window only.
     */
    public List<DispatchAttempt> findCalibrationEvidence() throws SQLException {
        List<DispatchAttempt> attempts = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_COMPLETE_WINDOW_ATTEMPTS);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                attempts.add(readDispatchAttempt(rows));
            }
        }
        return attempts;
    }

    private static DispatchAttempt readDispatchAttempt(ResultSet rows) throws SQLException {
        Timestamp finishedAt = rows.getTimestamp("finished_at");
        long duration = rows.getLong("duration_millis");
        Long durationMillis = rows.wasNull() ? null : duration;
        return new DispatchAttempt(
                rows.getString("attempt_id"),
                rows.getString("task_identity"),
                rows.getString("worker_id"),
                rows.getString("config_version"),
                rows.getInt("attempt_no"),
                rows.getTimestamp("started_at").toInstant(),
                finishedAt == null ? null : finishedAt.toInstant(),
                durationMillis,
                DispatchAttempt.Outcome.valueOf(rows.getString("outcome")));
    }

    /** Convenience overload used by callers that only have an {@link Instant}. */
    public void saveDispatchAttempt(
            String attemptId,
            String taskIdentity,
            String workerId,
            String configVersion,
            int attemptNo,
            Instant startedAt,
            Instant finishedAt,
            Long durationMillis,
            DispatchAttempt.Outcome outcome) throws SQLException {
        saveDispatchAttempt(new DispatchAttempt(
                attemptId, taskIdentity, workerId, configVersion, attemptNo,
                startedAt, finishedAt, durationMillis, outcome));
    }
}
