package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence schema.
 *
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL
 * compatibility mode and asserts the acceptance-criteria invariants:
 * attempts are linked to one task identity, both A/B arms share one
 * correlation id and one task input reference, and calibration evidence
 * only exposes complete configuration windows.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute(readMigration());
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
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("task-1", "worker-a", "cfg-1", 1, "COMPLETED", 1200L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version "
                             + "FROM measurement_dispatch_attempt WHERE task_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws Exception {
        insertConfigWindow("cfg-1", true);
        insertTask("task-2", "input-ref-2");
        insertAttempt("task-2", "worker-a", "cfg-1", 1, "FAILED", 500L);
        insertAttempt("task-2", "worker-b", "cfg-1", 2, "COMPLETED", 900L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM measurement_dispatch_attempt WHERE task_id = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abRunStoresBothArmsUnderOneCorrelationIdAndInputReference() throws Exception {
        insertConfigWindow("cfg-1", true);
        insertTask("task-3", "input-ref-3");
        insertAbRun("corr-1", "task-3", "input-ref-3", "cfg-1");
        insertAbArm("corr-1", "CONTROL", "worker-a", "COMPLETED", 800L);
        insertAbArm("corr-1", "TREATMENT", "worker-b", "COMPLETED", 700L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT r.correlation_id), COUNT(DISTINCT r.task_input_ref) "
                             + "FROM measurement_ab_run r "
                             + "JOIN measurement_ab_arm_outcome o ON o.run_id = r.run_id "
                             + "WHERE r.correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
            assertEquals(1, rs.getInt(2));
        }
    }

    @Test
    void calibrationEvidenceExcludesIncompleteConfigurationWindows() throws Exception {
        insertConfigWindow("cfg-complete", true);
        insertConfigWindow("cfg-open", false);
        insertTask("task-4", "input-ref-4");
        insertAttempt("task-4", "worker-a", "cfg-complete", 1, "COMPLETED", 100L);
        insertAttempt("task-4", "worker-b", "cfg-open", 2, "COMPLETED", 200L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT config_version FROM measurement_calibration_evidence")) {
            assertTrue(rs.next());
            assertEquals("cfg-complete", rs.getString("config_version"));
            assertTrue(!rs.next(), "open configuration window must not be returned");
        }
    }

    @Test
    void duplicateAttemptOrdinalForSameTaskIsRejected() throws Exception {
        insertConfigWindow("cfg-1", true);
        insertTask("task-5", "input-ref-5");
        insertAttempt("task-5", "worker-a", "cfg-1", 1, "FAILED", 100L);

        assertThrows(SQLException.class,
                () -> insertAttempt("task-5", "worker-b", "cfg-1", 1, "COMPLETED", 100L));
    }

    private String readMigration() throws Exception {
        return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    private void insertConfigWindow(String version, boolean complete) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_config_window "
                    + "(config_version, window_started_at, window_closed_at, is_complete) VALUES ('"
                    + version + "', TIMESTAMP '2026-11-29 00:00:00', "
                    + (complete ? "TIMESTAMP '2026-11-29 12:00:00'" : "NULL") + ", "
                    + complete + ")");
        }
    }

    private void insertTask(String taskId, String inputRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_task_identity (task_id, task_input_ref) VALUES ('"
                    + taskId + "', '" + inputRef + "')");
        }
    }

    private void insertAttempt(String taskId, String workerId, String configVersion,
                               int ordinal, String outcome, long durationMs) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_dispatch_attempt "
                    + "(task_id, worker_id, config_version, attempt_ordinal, outcome, duration_ms, "
                    + "started_at, finished_at) VALUES ('" + taskId + "', '" + workerId + "', '"
                    + configVersion + "', " + ordinal + ", '" + outcome + "', " + durationMs
                    + ", TIMESTAMP '2026-11-29 00:00:00', TIMESTAMP '2026-11-29 00:00:01')");
        }
    }

    private void insertAbRun(String correlationId, String taskId, String inputRef,
                             String configVersion) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_ab_run "
                    + "(correlation_id, task_id, task_input_ref, config_version) VALUES ('"
                    + correlationId + "', '" + taskId + "', '" + inputRef + "', '"
                    + configVersion + "')");
        }
    }

    private void insertAbArm(String correlationId, String arm, String workerId,
                             String outcome, long durationMs) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_ab_arm_outcome "
                    + "(run_id, arm, worker_id, outcome, duration_ms) SELECT run_id, '" + arm
                    + "', '" + workerId + "', '" + outcome + "', " + durationMs
                    + " FROM measurement_ab_run WHERE correlation_id = '" + correlationId + "'");
        }
    }
}