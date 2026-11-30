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
 * Focused schema verification for the measurement evidence tables.
 *
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL
 * compatibility mode so the constraints that carry the acceptance criteria
 * (attempt linkage, correlation linkage, closed outcome set) are exercised
 * without requiring a live PostgreSQL instance in CI.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
    void storesDispatchOutcomeWithWorkerDurationAndConfigVersion() throws Exception {
        insertAttempt("task-1", 1, "corr-1", "worker-a", "solo", "input-1", "cfg-7", "succeeded", 1200L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM dispatch_attempt")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("succeeded", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("config_version"));
        }
    }

    @Test
    void storesBothShadowArmsUnderOneCorrelationAndOneInputReference() throws Exception {
        insertAttempt("task-2", 1, "corr-2", "worker-a", "shadow_a", "input-2", "cfg-7", "succeeded", 900L);
        insertAttempt("task-2", 2, "corr-2", "worker-b", "shadow_b", "input-2", "cfg-7", "failed", 1100L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS n, COUNT(DISTINCT task_input_ref) AS inputs "
                             + "FROM dispatch_attempt WHERE correlation_id = 'corr-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("n"));
            assertEquals(1, rs.getInt("inputs"));
        }
    }

    @Test
    void linksRequeuedAttemptsToOneTaskIdentity() throws Exception {
        insertAttempt("task-3", 1, "corr-3a", "worker-a", "solo", "input-3", "cfg-7", "failed", 500L);
        insertAttempt("task-3", 2, "corr-3b", "worker-b", "solo", "input-3", "cfg-7", "succeeded", 700L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS n FROM dispatch_attempt WHERE task_identity = 'task-3'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("n"));
        }
    }

    @Test
    void rejectsDuplicateAttemptNumberForSameTask() throws Exception {
        insertAttempt("task-4", 1, "corr-4", "worker-a", "solo", "input-4", "cfg-7", "succeeded", 100L);

        assertThrows(SQLException.class, () ->
                insertAttempt("task-4", 1, "corr-4b", "worker-b", "solo", "input-4", "cfg-7", "failed", 200L));
    }

    @Test
    void rejectsOutcomeOutsideClosedSet() {
        assertThrows(SQLException.class, () ->
                insertAttempt("task-5", 1, "corr-5", "worker-a", "solo", "input-5", "cfg-7", "running", 100L));
    }

    @Test
    void calibrationWindowQueryReturnsOnlyCompleteConfigWindow() throws Exception {
        insertAttempt("task-6", 1, "corr-6", "worker-a", "solo", "input-6", "cfg-7", "succeeded", 100L);
        insertAttempt("task-7", 1, "corr-7", "worker-a", "solo", "input-7", "cfg-8", "succeeded", 100L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS n FROM dispatch_attempt WHERE config_version = 'cfg-7'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("n"));
        }
    }

    private void insertAttempt(String taskIdentity, int attemptNo, String correlationId, String workerId,
                               String arm, String taskInputRef, String configVersion, String outcome,
                               long durationMs) throws SQLException {
        String sql = "INSERT INTO dispatch_attempt (task_identity, attempt_no, correlation_id, worker_id, arm, "
                + "task_input_ref, config_version, outcome, duration_ms, started_at, finished_at) VALUES ("
                + "'" + taskIdentity + "', " + attemptNo + ", '" + correlationId + "', '" + workerId + "', '"
                + arm + "', '" + taskInputRef + "', '" + configVersion + "', '" + outcome + "', " + durationMs
                + ", TIMESTAMP '2026-11-29 22:34:35+00', TIMESTAMP '2026-11-29 22:34:36+00')";
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }
}
