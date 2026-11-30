package com.eneik.factory.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the evidence baseline measurement storage.
 * Runs the migration against an in-memory H2 database in PostgreSQL mode and
 * asserts the acceptance criteria that are enforceable at the storage layer.
 */
class MeasurementStorageSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__evidence_baseline_measurement_storage.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        insertWindow("cfg-1", true);
        UUID taskId = UUID.randomUUID();
        insertTask(taskId, "input-ref-1");
        insertAttempt(UUID.randomUUID(), taskId, "worker-7", 1, 1234L, "COMPLETED", "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, configuration_version FROM dispatch_attempt")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        insertWindow("cfg-1", true);
        UUID correlationId = UUID.randomUUID();
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO shadow_ab_run (correlation_id, task_input_ref, configuration_version) "
                    + "VALUES ('" + correlationId + "', 'input-ref-9', 'cfg-1')");
            statement.execute("INSERT INTO shadow_ab_arm_outcome "
                    + "(correlation_id, arm, worker_id, duration_ms, outcome) VALUES "
                    + "('" + correlationId + "', 'CONTROL', 'worker-a', 100, 'COMPLETED')");
            statement.execute("INSERT INTO shadow_ab_arm_outcome "
                    + "(correlation_id, arm, worker_id, duration_ms, outcome) VALUES "
                    + "('" + correlationId + "', 'TREATMENT', 'worker-b', 90, 'COMPLETED')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS c FROM shadow_ab_arm_outcome WHERE correlation_id = '" + correlationId + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("c"));
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT task_input_ref FROM shadow_ab_run WHERE correlation_id = '" + correlationId + "'")) {
            assertTrue(rs.next());
            assertEquals("input-ref-9", rs.getString("task_input_ref"));
        }
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws Exception {
        insertWindow("cfg-1", true);
        UUID taskId = UUID.randomUUID();
        insertTask(taskId, "input-ref-2");
        insertAttempt(UUID.randomUUID(), taskId, "worker-1", 1, 500L, "FAILED", "cfg-1");
        insertAttempt(UUID.randomUUID(), taskId, "worker-2", 2, 400L, "COMPLETED", "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS c FROM dispatch_attempt WHERE task_id = '" + taskId + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("c"));
        }
    }

    @Test
    void calibrationEvidenceExcludesIncompleteConfigurationWindows() throws Exception {
        insertWindow("cfg-complete", true);
        insertWindow("cfg-open", false);
        UUID taskA = UUID.randomUUID();
        UUID taskB = UUID.randomUUID();
        insertTask(taskA, "input-ref-a");
        insertTask(taskB, "input-ref-b");
        insertAttempt(UUID.randomUUID(), taskA, "worker-1", 1, 100L, "COMPLETED", "cfg-complete");
        insertAttempt(UUID.randomUUID(), taskB, "worker-2", 1, 200L, "COMPLETED", "cfg-open");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT configuration_version FROM calibration_evidence")) {
            assertTrue(rs.next());
            assertEquals("cfg-complete", rs.getString("configuration_version"));
            assertTrue(!rs.next(), "calibration_evidence must not expose incomplete windows");
        }
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() throws Exception {
        insertWindow("cfg-1", true);
        UUID taskId = UUID.randomUUID();
        insertTask(taskId, "input-ref-3");
        insertAttempt(UUID.randomUUID(), taskId, "worker-1", 1, 100L, "FAILED", "cfg-1");
        assertThrows(SQLException.class,
                () -> insertAttempt(UUID.randomUUID(), taskId, "worker-2", 1, 100L, "COMPLETED", "cfg-1"));
    }

    private void insertWindow(String version, boolean complete) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO configuration_window "
                    + "(configuration_version, opened_at, closed_at, is_complete) VALUES "
                    + "('" + version + "', TIMESTAMP '2026-01-01 00:00:00', "
                    + (complete ? "TIMESTAMP '2026-01-02 00:00:00'" : "NULL") + ", " + complete + ")");
        }
    }

    private void insertTask(UUID taskId, String inputRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO dispatch_task (task_id, task_input_ref) VALUES "
                    + "('" + taskId + "', '" + inputRef + "')");
        }
    }

    private void insertAttempt(UUID attemptId, UUID taskId, String workerId, int attemptNumber,
                               long durationMs, String outcome, String configurationVersion) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO dispatch_attempt "
                    + "(attempt_id, task_id, worker_id, attempt_number, duration_ms, outcome, configuration_version) "
                    + "VALUES ('" + attemptId + "', '" + taskId + "', '" + workerId + "', " + attemptNumber
                    + ", " + durationMs + ", '" + outcome + "', '" + configurationVersion + "')");
        }
    }
}
