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
 * Storage access for pool dispatch telemetry and Shadow A/B evidence.
 *
 * <p>All terminal writes are conditional (guarded) updates so a concurrent
 * writer can never resurrect an already-finished attempt.</p>
 */
public final class MeasurementRepository {

    private final Connection connection;

    public MeasurementRepository(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    public void openConfigurationWindow(String configurationVersion, Instant openedAt)
            throws SQLException {
        String sql = "INSERT INTO configuration_window (configuration_version, opened_at) "
                + "VALUES (?, ?) ON CONFLICT (configuration_version) DO NOTHING";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, configurationVersion);
            ps.setTimestamp(2, Timestamp.from(openedAt));
            ps.executeUpdate();
        }
    }

    public void closeConfigurationWindow(String configurationVersion, Instant closedAt)
            throws SQLException {
        String sql = "UPDATE configuration_window SET closed_at = ? "
                + "WHERE configuration_version = ? AND closed_at IS NULL";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.from(closedAt));
            ps.setString(2, configurationVersion);
            ps.executeUpdate();
        }
    }

    public void ensureTaskIdentity(String taskIdentityId) throws SQLException {
        String sql = "INSERT INTO task_identity (task_identity_id) VALUES (?) "
                + "ON CONFLICT (task_identity_id) DO NOTHING";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, taskIdentityId);
            ps.executeUpdate();
        }
    }

    public long startAttempt(String taskIdentityId, String workerId, int attemptOrdinal,
                             Instant startedAt, String configurationVersion) throws SQLException {
        ensureTaskIdentity(taskIdentityId);
        String sql = "INSERT INTO dispatch_attempt "
                + "(task_identity_id, worker_id, attempt_ordinal, started_at, configuration_version) "
                + "VALUES (?, ?, ?, ?, ?) RETURNING attempt_id";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, taskIdentityId);
            ps.setString(2, workerId);
            ps.setInt(3, attemptOrdinal);
            ps.setTimestamp(4, Timestamp.from(startedAt));
            ps.setString(5, configurationVersion);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("attempt insert returned no id");
                }
                return rs.getLong(1);
            }
        }
    }

    /**
     * Atomically finishes an attempt. Returns false when the attempt was already
     * terminal (guarded update matched no row), so callers cannot double-record.
     */
    public boolean finishAttempt(long attemptId, String outcome, Instant finishedAt,
                                 long durationMs) throws SQLException {
        String sql = "UPDATE dispatch_attempt "
                + "SET outcome = ?, finished_at = ?, duration_ms = ? "
                + "WHERE attempt_id = ? AND outcome IS NULL";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, outcome);
            ps.setTimestamp(2, Timestamp.from(finishedAt));
            ps.setLong(3, durationMs);
            ps.setLong(4, attemptId);
            return ps.executeUpdate() == 1;
        }
    }

    public void recordAbArm(String correlationId, String arm, String taskInputRef,
                            String taskIdentityId, Long attemptId, String configurationVersion)
            throws SQLException {
        ensureTaskIdentity(taskIdentityId);
        String sql = "INSERT INTO ab_run "
                + "(correlation_id, arm, task_input_ref, task_identity_id, attempt_id, "
                + "configuration_version) VALUES (?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (correlation_id, arm) DO NOTHING";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, correlationId);
            ps.setString(2, arm);
            ps.setString(3, taskInputRef);
            ps.setString(4, taskIdentityId);
            if (attemptId == null) {
                ps.setNull(5, java.sql.Types.BIGINT);
            } else {
                ps.setLong(5, attemptId);
            }
            ps.setString(6, configurationVersion);
            ps.executeUpdate();
        }
    }

    public boolean finishAbArm(String correlationId, String arm, String outcome)
            throws SQLException {
        String sql = "UPDATE ab_run SET outcome = ? "
                + "WHERE correlation_id = ? AND arm = ? AND outcome IS NULL";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, outcome);
            ps.setString(2, correlationId);
            ps.setString(3, arm);
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Calibration evidence: only records belonging to a fully closed configuration
     * window are returned, so partial windows never bias weight calibration.
     */
    public List<AttemptRecord> completedAttemptsInClosedWindows() throws SQLException {
        String sql = "SELECT a.attempt_id, a.task_identity_id, a.worker_id, a.attempt_ordinal, "
                + "a.duration_ms, a.outcome, a.configuration_version "
                + "FROM dispatch_attempt a "
                + "JOIN configuration_window w "
                + "  ON w.configuration_version = a.configuration_version "
                + "WHERE w.closed_at IS NOT NULL AND a.outcome IS NOT NULL "
                + "ORDER BY a.attempt_id";
        List<AttemptRecord> records = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                records.add(new AttemptRecord(
                        rs.getLong("attempt_id"),
                        rs.getString("task_identity_id"),
                        rs.getString("worker_id"),
                        rs.getInt("attempt_ordinal"),
                        rs.getLong("duration_ms"),
                        rs.getString("outcome"),
                        rs.getString("configuration_version")));
            }
        }
        return records;
    }

    public record AttemptRecord(long attemptId, String taskIdentityId, String workerId,
                                int attemptOrdinal, long durationMs, String outcome,
                                String configurationVersion) {
    }
}
