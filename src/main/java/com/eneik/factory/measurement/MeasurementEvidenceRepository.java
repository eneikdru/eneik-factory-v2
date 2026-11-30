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
import javax.sql.DataSource;

/**
 * Persistence for pool dispatch and Shadow A/B measurement evidence.
 *
 * <p>Uses plain JDBC against the application {@link DataSource} so the slice adds no
 * dependency beyond what the runtime already provides. Every state transition is a
 * guarded {@code UPDATE ... WHERE status = ?} style statement; this repository only
 * inserts immutable evidence rows, so no read-then-save window exists.</p>
 */
public class MeasurementEvidenceRepository {

    private final DataSource dataSource;

    public MeasurementEvidenceRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /**
     * Records a single dispatch attempt. Requeued attempts share the same
     * {@code taskIdentity} so both attempts link to one task identity.
     */
    public void recordDispatch(DispatchRecord record) {
        Objects.requireNonNull(record, "record");
        String sql = "INSERT INTO measurement_dispatch "
                + "(task_identity, correlation_id, worker_id, configuration_version, "
                + " task_input_ref, attempt_number, outcome, duration_millis, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, record.taskIdentity());
            statement.setString(2, record.correlationId());
            statement.setString(3, record.workerId());
            statement.setString(4, record.configurationVersion());
            statement.setString(5, record.taskInputRef());
            statement.setInt(6, record.attemptNumber());
            statement.setString(7, record.outcome().name());
            statement.setLong(8, record.durationMillis());
            statement.setTimestamp(9, Timestamp.from(record.recordedAt()));
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new MeasurementEvidenceException("Failed to record dispatch evidence", e);
        }
    }

    /**
     * Records one arm of a Shadow A/B run. Both arms must carry the same
     * {@code correlationId} and the identical {@code taskInputRef}.
     */
    public void recordAbArm(AbArmRecord record) {
        Objects.requireNonNull(record, "record");
        String sql = "INSERT INTO measurement_ab_arm "
                + "(correlation_id, arm, task_input_ref, worker_id, configuration_version, "
                + " outcome, duration_millis, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, record.correlationId());
            statement.setString(2, record.arm());
            statement.setString(3, record.taskInputRef());
            statement.setString(4, record.workerId());
            statement.setString(5, record.configurationVersion());
            statement.setString(6, record.outcome().name());
            statement.setLong(7, record.durationMillis());
            statement.setTimestamp(8, Timestamp.from(record.recordedAt()));
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new MeasurementEvidenceException("Failed to record A/B arm evidence", e);
        }
    }

    /**
     * Returns dispatch evidence restricted to a complete configuration window.
     * A window is complete only when {@code window_closed_at} is set, so partial
     * calibration cycles never leak into scoring.
     */
    public List<DispatchRecord> findCompleteWindowEvidence(String configurationVersion) {
        Objects.requireNonNull(configurationVersion, "configurationVersion");
        String sql = "SELECT d.task_identity, d.correlation_id, d.worker_id, "
                + " d.configuration_version, d.task_input_ref, d.attempt_number, "
                + " d.outcome, d.duration_millis, d.recorded_at "
                + "FROM measurement_dispatch d "
                + "JOIN measurement_configuration c "
                + "  ON c.configuration_version = d.configuration_version "
                + "WHERE d.configuration_version = ? AND c.window_closed_at IS NOT NULL "
                + "ORDER BY d.recorded_at ASC";
        List<DispatchRecord> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, configurationVersion);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    results.add(new DispatchRecord(
                            rs.getString("task_identity"),
                            rs.getString("correlation_id"),
                            rs.getString("worker_id"),
                            rs.getString("configuration_version"),
                            rs.getString("task_input_ref"),
                            rs.getInt("attempt_number"),
                            Outcome.valueOf(rs.getString("outcome")),
                            rs.getLong("duration_millis"),
                            rs.getTimestamp("recorded_at").toInstant()));
                }
            }
        } catch (SQLException e) {
            throw new MeasurementEvidenceException("Failed to query window evidence", e);
        }
        return results;
    }

    /** Outcome of a dispatch attempt. */
    public enum Outcome {
        SUCCESS,
        FAILURE,
        REQUEUED
    }

    /** Immutable dispatch evidence row. */
    public record DispatchRecord(
            String taskIdentity,
            String correlationId,
            String workerId,
            String configurationVersion,
            String taskInputRef,
            int attemptNumber,
            Outcome outcome,
            long durationMillis,
            Instant recordedAt) {

        public DispatchRecord {
            Objects.requireNonNull(taskIdentity, "taskIdentity");
            Objects.requireNonNull(correlationId, "correlationId");
            Objects.requireNonNull(workerId, "workerId");
            Objects.requireNonNull(configurationVersion, "configurationVersion");
            Objects.requireNonNull(taskInputRef, "taskInputRef");
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(recordedAt, "recordedAt");
            if (attemptNumber < 1) {
                throw new IllegalArgumentException("attemptNumber must be >= 1");
            }
            if (durationMillis < 0) {
                throw new IllegalArgumentException("durationMillis must be >= 0");
            }
        }
    }

    /** Immutable Shadow A/B arm evidence row. */
    public record AbArmRecord(
            String correlationId,
            String arm,
            String taskInputRef,
            String workerId,
            String configurationVersion,
            Outcome outcome,
            long durationMillis,
            Instant recordedAt) {

        public AbArmRecord {
            Objects.requireNonNull(correlationId, "correlationId");
            Objects.requireNonNull(arm, "arm");
            Objects.requireNonNull(taskInputRef, "taskInputRef");
            Objects.requireNonNull(workerId, "workerId");
            Objects.requireNonNull(configurationVersion, "configurationVersion");
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(recordedAt, "recordedAt");
            if (!"A".equals(arm) && !"B".equals(arm)) {
                throw new IllegalArgumentException("arm must be A or B");
            }
            if (durationMillis < 0) {
                throw new IllegalArgumentException("durationMillis must be >= 0");
            }
        }
    }
}
