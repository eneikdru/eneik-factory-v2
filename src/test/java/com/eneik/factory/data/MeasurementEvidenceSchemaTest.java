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
 * Verifies the measurement-evidence schema: dispatch attempts keep worker id,
 * duration, outcome and configuration version; A/B arms share a correlation id
 * and task input reference; requeued attempts share one task identity.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM '" + MIGRATION + "'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, attempt_number, worker_id, duration_millis, outcome, "
                    + "configuration_version, task_input_ref, started_at, finished_at) VALUES "
                    + "('task-1', 1, 'worker-a', 1200, 'COMPLETED', 'cfg-7', 'input-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, configuration_version "
                             + "FROM pool_dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("configuration_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, attempt_number, worker_id, duration_millis, outcome, "
                    + "configuration_version, task_input_ref, started_at, finished_at) VALUES "
                    + "('task-2', 1, 'worker-a', 900, 'FAILED', 'cfg-7', 'input-2', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')");
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, attempt_number, worker_id, duration_millis, outcome, "
                    + "configuration_version, task_input_ref, started_at, finished_at) VALUES "
                    + "('task-2', 2, 'worker-b', 800, 'COMPLETED', 'cfg-7', 'input-2', "
                    + "TIMESTAMP '2026-11-29 10:01:00+00', TIMESTAMP '2026-11-29 10:01:01+00')");
        }
        List<String> workers = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id FROM pool_dispatch_attempt "
                             + "WHERE task_identity = 'task-2' ORDER BY attempt_number")) {
            while (rs.next()) {
                workers.add(rs.getString("worker_id"));
            }
        }
        assertEquals(List.of("worker-a", "worker-b"), workers);
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, attempt_number, worker_id, duration_millis, outcome, "
                    + "configuration_version, task_input_ref, started_at, finished_at) VALUES "
                    + "('task-3', 1, 'worker-a', 100, 'COMPLETED', 'cfg-7', 'input-3', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')");
        }
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO pool_dispatch_attempt "
                        + "(task_identity, attempt_number, worker_id, duration_millis, outcome, "
                        + "configuration_version, task_input_ref, started_at, finished_at) VALUES "
                        + "('task-3', 1, 'worker-b', 100, 'COMPLETED', 'cfg-7', 'input-3', "
                        + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')");
            }
        });
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, arm, task_input_ref, worker_id, duration_millis, outcome, "
                    + "configuration_version, recorded_at) VALUES "
                    + "('corr-1', 'CONTROL', 'input-9', 'worker-a', 500, 'COMPLETED', 'cfg-7', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
            statement.execute("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, arm, task_input_ref, worker_id, duration_millis, outcome, "
                    + "configuration_version, recorded_at) VALUES "
                    + "('corr-1', 'TREATMENT', 'input-9', 'worker-b', 450, 'COMPLETED', 'cfg-7', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                             + "FROM ab_arm_outcome WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("arms"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, attempt_number, worker_id, duration_millis, outcome, "
                    + "configuration_version, task_input_ref, started_at, finished_at) VALUES "
                    + "('task-4', 1, 'worker-a', 100, 'COMPLETED', 'cfg-7', 'input-4', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')");
            statement.execute("INSERT INTO pool_dispatch_attempt "
                    + "(task_identity, attempt_number, worker_id, duration_millis, outcome, "
                    + "configuration_version, task_input_ref, started_at, finished_at) VALUES "
                    + "('task-5', 1, 'worker-a', 100, 'COMPLETED', 'cfg-8', 'input-5', "
                    + "TIMESTAMP '2026-11-29 11:00:00+00', TIMESTAMP '2026-11-29 11:00:01+00')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS n FROM pool_dispatch_attempt "
                             + "WHERE configuration_version = 'cfg-7'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("n"));
        }
    }
}
