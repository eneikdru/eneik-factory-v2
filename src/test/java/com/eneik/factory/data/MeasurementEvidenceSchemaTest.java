package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence schema introduced by
 * V20261129223435304__create_measurement_evidence_schema.sql.
 */
class MeasurementEvidenceSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:measurement_evidence;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223435304__create_measurement_evidence_schema.sql'");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        seedConfiguration("cfg-1");
        seedTaskIdentity("task-1", "input-ref-1");

        insertDispatch("task-1", "worker-7", 1234L, "COMPLETED", "cfg-1", null, null, 1);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT worker_id, duration_millis, outcome, configuration_version "
                     + "FROM measurement_dispatch_record WHERE task_identity_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        seedConfiguration("cfg-1");
        seedTaskIdentity("task-ab", "input-ref-ab");

        insertDispatch("task-ab", "worker-a", 100L, "COMPLETED", "cfg-1", "corr-42", "A", 1);
        insertDispatch("task-ab", "worker-b", 200L, "FAILED", "cfg-1", "corr-42", "B", 2);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT COUNT(*) AS c FROM measurement_dispatch_record WHERE correlation_id = 'corr-42'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("c"));
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT task_input_ref FROM measurement_task_identity WHERE task_identity_id = 'task-ab'")) {
            assertTrue(rs.next());
            assertEquals("input-ref-ab", rs.getString("task_input_ref"));
        }
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws SQLException {
        seedConfiguration("cfg-1");
        seedTaskIdentity("task-req", "input-ref-req");

        insertDispatch("task-req", "worker-1", 50L, "REQUEUED", "cfg-1", null, null, 1);
        insertDispatch("task-req", "worker-2", 75L, "COMPLETED", "cfg-1", null, null, 2);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT COUNT(*) AS c FROM measurement_dispatch_record WHERE task_identity_id = 'task-req'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("c"));
        }
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() throws SQLException {
        seedConfiguration("cfg-1");
        seedTaskIdentity("task-dup", "input-ref-dup");

        insertDispatch("task-dup", "worker-1", 10L, "COMPLETED", "cfg-1", null, null, 1);

        assertThrows(SQLException.class, () ->
            insertDispatch("task-dup", "worker-2", 20L, "COMPLETED", "cfg-1", null, null, 1));
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        seedConfiguration("cfg-complete");
        seedConfiguration("cfg-open");
        seedTaskIdentity("task-cal", "input-ref-cal");

        insertDispatch("task-cal", "worker-1", 10L, "COMPLETED", "cfg-complete", null, null, 1);
        insertDispatch("task-cal", "worker-2", 20L, "COMPLETED", "cfg-open", null, null, 2);

        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_configuration_window "
                + "(configuration_version, window_start, window_end, is_complete) VALUES "
                + "('cfg-complete', TIMESTAMP '2026-01-01 00:00:00+00', TIMESTAMP '2026-01-02 00:00:00+00', TRUE)");
            statement.execute("INSERT INTO measurement_configuration_window "
                + "(configuration_version, window_start, window_end, is_complete) VALUES "
                + "('cfg-open', TIMESTAMP '2026-01-02 00:00:00+00', TIMESTAMP '2026-01-03 00:00:00+00', FALSE)");
        }

        List<String> versions = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT DISTINCT d.configuration_version FROM measurement_dispatch_record d "
                     + "JOIN measurement_configuration_window w "
                     + "ON w.configuration_version = d.configuration_version "
                     + "WHERE w.is_complete = TRUE ORDER BY d.configuration_version")) {
            while (rs.next()) {
                versions.add(rs.getString(1));
            }
        }

        assertEquals(List.of("cfg-complete"), versions);
    }

    private void seedConfiguration(String version) throws SQLException {
        try (var ps = connection.prepareStatement(
            "INSERT INTO measurement_configuration (configuration_version, description) VALUES (?, ?)")) {
            ps.setString(1, version);
            ps.setString(2, "test configuration " + version);
            ps.executeUpdate();
        }
    }

    private void seedTaskIdentity(String id, String inputRef) throws SQLException {
        try (var ps = connection.prepareStatement(
            "INSERT INTO measurement_task_identity (task_identity_id, task_input_ref) VALUES (?, ?)")) {
            ps.setString(1, id);
            ps.setString(2, inputRef);
            ps.executeUpdate();
        }
    }

    private void insertDispatch(String taskIdentityId, String workerId, long durationMillis,
                                String outcome, String configurationVersion, String correlationId,
                                String abArm, int attemptNumber) throws SQLException {
        try (var ps = connection.prepareStatement(
            "INSERT INTO measurement_dispatch_record "
                + "(task_identity_id, worker_id, duration_millis, outcome, configuration_version, "
                + "correlation_id, ab_arm, attempt_number) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, taskIdentityId);
            ps.setString(2, workerId);
            ps.setLong(3, durationMillis);
            ps.setString(4, outcome);
            ps.setString(5, configurationVersion);
            ps.setString(6, correlationId);
            ps.setString(7, abArm);
            ps.setInt(8, attemptNumber);
            ps.executeUpdate();
        }
    }
}
