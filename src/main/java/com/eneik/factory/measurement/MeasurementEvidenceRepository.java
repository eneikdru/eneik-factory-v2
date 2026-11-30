package com.eneik.factory.measurement;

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
 * JDBC-backed storage for measurement evidence.
 *
 * <p>Every pool dispatch attempt is recorded with the worker id, duration,
 * outcome and the configuration version in force. Requeued attempts share a
 * single task identity. Shadow A/B arms share a correlation id and the same
 * task input reference. Calibration queries only return records from a
 * complete configuration window.</p>
 */
public final class MeasurementEvidenceRepository {

    private final Connection connection;

    public MeasurementEvidenceRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    public void registerConfigVersion(String configVersion, Instant windowStartedAt) throws SQLException {
        String sql = "INSERT INTO measurement_config_version (config_version, window_started_at) VALUES (?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, configVersion);
            ps.setTimestamp(2, Timestamp.from(windowStartedAt));
            ps.executeUpdate();
        }
    }

    public void closeConfigWindow(String configVersion, Instant windowClosedAt) throws SQLException {
        String sql = "UPDATE measurement_config_version SET window_closed_at = ? "
                + "WHERE config_version = ? AND window_closed_at IS NULL";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(windowClosedAt));
            ps.setString(2, configVersion);
            ps.executeUpdate();
        }
    }

    public void registerTaskIdentity(String taskIdentityId, String taskInputRef) throws SQLException {
        String sql = "INSERT INTO measurement_task_identity (task_identity_id, task_input_ref) VALUES (?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, taskIdentityId);
            ps.setString(2, taskInputRef);
            ps.executeUpdate();
        }
    }

    public void recordAttempt(DispatchAttempt attempt) throws SQLException {
        String sql = "INSERT INTO measurement_dispatch_attempt "
                + "(attempt_id, task_identity_id, worker_id, config_version, correlation_id, ab_arm, "
                + "attempt_number, started_at, duration_ms, outcome) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, attempt.attemptId());
            ps.setString(2, attempt.taskIdentityId());
            ps.setString(3, attempt.workerId());
            ps.setString(4, attempt.configVersion());
            ps.setString(5, attempt.correlationId());
            ps.setString(6, attempt.abArm());
            ps.setInt(7, attempt.attemptNumber());
            ps.setTimestamp(8, Timestamp.from(attempt.startedAt()));
            if (attempt.durationMs() == null) {
                ps.setNull(9, java.sql.Types.BIGINT);
            } else {
                ps.setLong(9, attempt.durationMs());
            }
            ps.setString(10, attempt.outcome());
            ps.executeUpdate();
        }
    }

    /**
     * Atomically transitions a RUNNING attempt to a terminal outcome.
     * The guarded WHERE clause prevents a concurrent writer from resurrecting
     * an attempt that already finished.
     */
    public boolean completeAttempt(String attemptId, String outcome, long durationMs) throws SQLException {
        String sql = "UPDATE measurement_dispatch_attempt SET outcome = ?, duration_ms = ? "
                + "WHERE attempt_id = ? AND outcome = 'RUNNING'";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, outcome);
            ps.setLong(2, durationMs);
            ps.setString(3, attemptId);
            return ps.executeUpdate() == 1;
        }
    }

    public List<DispatchAttempt> findAttemptsForTask(String taskIdentityId) throws SQLException {
        String sql = "SELECT attempt_id, task_identity_id, worker_id, config_version, correlation_id, ab_arm, "
                + "attempt_number, started_at, duration_ms, outcome "
                + "FROM measurement_dispatch_attempt WHERE task_identity_id = ? ORDER BY attempt_number";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, taskIdentityId);
            try (ResultSet rs = ps.executeQuery()) {
                List<DispatchAttempt> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(mapAttempt(rs));
                }
                return out;
            }
        }
    }

    public List<DispatchAttempt> findAbRun(String correlationId) throws SQLException {
        String sql = "SELECT attempt_id, task_identity_id, worker_id, config_version, correlation_id, ab_arm, "
                + "attempt_number, started_at, duration_ms, outcome "
                + "FROM measurement_dispatch_attempt WHERE correlation_id = ? ORDER BY ab_arm";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, correlationId);
            try (ResultSet rs = ps.executeQuery()) {
                List<DispatchAttempt> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(mapAttempt(rs));
                }
                return out;
            }
        }
    }

    /**
     * Returns only attempts whose configuration window is complete (closed).
     * This is the calibration evidence query.
     */
    public List<DispatchAttempt> findCalibrationEvidence() throws SQLException {
        String sql = "SELECT a.attempt_id, a.task_identity_id, a.worker_id, a.config_version, a.correlation_id, "
                + "a.ab_arm, a.attempt_number, a.started_at, a.duration_ms, a.outcome "
                + "FROM measurement_dispatch_attempt a "
                + "JOIN measurement_config_version c ON c.config_version = a.config_version "
                + "WHERE c.window_closed_at IS NOT NULL "
                + "ORDER BY a.config_version, a.attempt_number";
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            List<DispatchAttempt> out = new ArrayList<>();
            while (rs.next()) {
                out.add(mapAttempt(rs));
            }
            return out;
        }
    }

    private static DispatchAttempt mapAttempt(ResultSet rs) throws SQLException {
        long duration = rs.getLong("duration_ms");
        Long durationMs = rs.wasNull() ? null : duration;
        return new DispatchAttempt(
                rs.getString("attempt_id"),
                rs.getString("task_identity_id"),
                rs.getString("worker_id"),
                rs.getString("config_version"),
                rs.getString("correlation_id"),
                rs.getString("ab_arm"),
                rs.getInt("attempt_number"),
                rs.getTimestamp("started_at").toInstant(),
                durationMs,
                rs.getString("outcome"));
    }

    public record DispatchAttempt(
            String attemptId,
            String taskIdentityId,
            String workerId,
            String configVersion,
            String correlationId,
            String abArm,
            int attemptNumber,
            Instant startedAt,
            Long durationMs,
            String outcome) {
    }
}
