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
 * JDBC storage for measurement evidence: dispatch attempts, Shadow A/B runs and
 * calibration windows. All writes are single statements so a failure leaves no
 * partial evidence behind.
 */
public final class MeasurementEvidenceRepository {

    public enum Outcome { SUCCEEDED, FAILED, REQUEUED }

    public record DispatchAttempt(
            long id,
            long taskIdentityId,
            int attemptNo,
            String workerId,
            Outcome outcome,
            long durationMs,
            long configurationVersionId,
            String correlationId) {
    }

    public record AbRun(
            long id,
            String correlationId,
            String taskInputRef,
            String arm,
            long dispatchAttemptId,
            long configurationVersionId) {
    }

    private final Connection connection;

    public MeasurementEvidenceRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    /** Returns the identity row for a task reference, creating it once if absent. */
    public long taskIdentity(String taskRef) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO task_identity (task_ref) VALUES (?) ON CONFLICT (task_ref) DO NOTHING")) {
            insert.setString(1, taskRef);
            insert.executeUpdate();
        }
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT id FROM task_identity WHERE task_ref = ?")) {
            select.setString(1, taskRef);
            try (ResultSet rs = select.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("task_identity missing after insert: " + taskRef);
                }
                return rs.getLong(1);
            }
        }
    }

    /**
     * Records one dispatch attempt. The attempt number is derived from the
     * existing rows for the same task identity, so a requeued task keeps a
     * single identity and gains a second, linked attempt row.
     */
    public long recordAttempt(
            long taskIdentityId,
            String workerId,
            Outcome outcome,
            long durationMs,
            long configurationVersionId,
            String correlationId) throws SQLException {
        int attemptNo;
        try (PreparedStatement next = connection.prepareStatement(
                "SELECT COALESCE(MAX(attempt_no), 0) + 1 FROM dispatch_attempt WHERE task_identity_id = ?")) {
            next.setLong(1, taskIdentityId);
            try (ResultSet rs = next.executeQuery()) {
                rs.next();
                attemptNo = rs.getInt(1);
            }
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity_id, attempt_no, worker_id, outcome, "
                        + "duration_ms, configuration_version_id, correlation_id, finished_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")) {
            insert.setLong(1, taskIdentityId);
            insert.setInt(2, attemptNo);
            insert.setString(3, workerId);
            insert.setString(4, outcome.name());
            insert.setLong(5, durationMs);
            insert.setLong(6, configurationVersionId);
            insert.setString(7, correlationId);
            insert.setTimestamp(8, Timestamp.from(Instant.now()));
            try (ResultSet rs = insert.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /** Stores one arm of a Shadow A/B run under the shared correlation id. */
    public long recordAbRun(
            String correlationId,
            String taskInputRef,
            String arm,
            long dispatchAttemptId,
            long configurationVersionId) throws SQLException {
        if (!"A".equals(arm) && !"B".equals(arm)) {
            throw new IllegalArgumentException("arm must be A or B, got " + arm);
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO ab_run (correlation_id, task_input_ref, arm, dispatch_attempt_id, "
                        + "configuration_version_id) VALUES (?, ?, ?, ?, ?) RETURNING id")) {
            insert.setString(1, correlationId);
            insert.setString(2, taskInputRef);
            insert.setString(3, arm);
            insert.setLong(4, dispatchAttemptId);
            insert.setLong(5, configurationVersionId);
            try (ResultSet rs = insert.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /** Closes a calibration window; guarded so a closed window is never reopened. */
    public boolean closeWindow(long windowId, Instant closedAt) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE calibration_window SET closed_at = ? WHERE id = ? AND closed_at IS NULL")) {
            update.setTimestamp(1, Timestamp.from(closedAt));
            update.setLong(2, windowId);
            return update.executeUpdate() == 1;
        }
    }

    /**
     * Returns attempts that belong to a complete configuration window only.
     * Incomplete windows are excluded so calibration never scores partial evidence.
     */
    public List<DispatchAttempt> attemptsInCompleteWindows(long configurationVersionId) throws SQLException {
        String sql = "SELECT a.id, a.task_identity_id, a.attempt_no, a.worker_id, a.outcome, "
                + "a.duration_ms, a.configuration_version_id, a.correlation_id "
                + "FROM dispatch_attempt a "
                + "JOIN calibration_window w ON w.configuration_version_id = a.configuration_version_id "
                + "WHERE a.configuration_version_id = ? AND w.closed_at IS NOT NULL "
                + "AND a.finished_at IS NOT NULL "
                + "ORDER BY a.task_identity_id, a.attempt_no";
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            select.setLong(1, configurationVersionId);
            try (ResultSet rs = select.executeQuery()) {
                List<DispatchAttempt> attempts = new ArrayList<>();
                while (rs.next()) {
                    attempts.add(new DispatchAttempt(
                            rs.getLong(1),
                            rs.getLong(2),
                            rs.getInt(3),
                            rs.getString(4),
                            Outcome.valueOf(rs.getString(5)),
                            rs.getLong(6),
                            rs.getLong(7),
                            rs.getString(8)));
                }
                return attempts;
            }
        }
    }
}
