package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence schema.
 *
 * <p>Applies the Flyway migration SQL to an in-memory H2 database and asserts the
 * acceptance-criteria invariants: attempts store worker id, duration, outcome and the
 * configuration version in force; Shadow A/B arms share a correlation id and task input
 * reference; requeued attempts link to one task identity; calibration can restrict to
 * complete configuration windows; and the integrity constraints reject bad rows.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:measurement;DB_CLOSE_DELAY=-1", "sa", "");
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
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("a-1", "task-1", "corr-1", "SINGLE", "worker-7", "cfg-1", 1, 1200L, "COMPLETED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version "
                             + "FROM measurement_dispatch_attempt WHERE attempt_id = 'a-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void shadowArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("a-1", "task-1", "corr-9", "SHADOW_A", "worker-1", "cfg-1", 1, 900L, "COMPLETED");
        insertAttempt("a-2", "task-1", "corr-9", "SHADOW_B", "worker-2", "cfg-1", 2, 1100L, "FAILED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT d.task_id) AS tasks, COUNT(DISTINCT t.task_input_ref) AS refs "
                             + "FROM measurement_dispatch_attempt d "
                             + "JOIN measurement_task_identity t ON t.task_id = d.task_id "
                             + "WHERE d.correlation_id = 'corr-9'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("tasks"));
            assertEquals(1, rs.getInt("refs"));
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws Exception {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("a-1", "task-1", "corr-1", "SINGLE", "worker-1", "cfg-1", 1, 500L, "REQUEUED");
        insertAttempt("a-2", "task-1", "corr-2", "SINGLE", "worker-2", "cfg-1", 2, 700L, "COMPLETED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM measurement_dispatch_attempt WHERE task_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigWindows() throws Exception {
        insertConfigWindow("cfg-complete", true);
        insertConfigWindow("cfg-open", false);
        insertTask("task-1", "input-ref-1");
        insertAttempt("a-1", "task-1", "corr-1", "SINGLE", "worker-1", "cfg-complete", 1, 400L, "COMPLETED");
        insertAttempt("a-2", "task-1", "corr-2", "SINGLE", "worker-2", "cfg-open", 2, 600L, "COMPLETED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT d.config_version FROM measurement_dispatch_attempt d "
                             + "JOIN measurement_config_window w ON w.config_version = d.config_version "
                             + "WHERE w.closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals("cfg-complete", rs.getString("config_version"));
            assertTrue(!rs.next());
        }
    }

    @Test
    void invalidOutcomeIsRejected() {
        assertThrows(SQLException.class, () -> {
            insertConfigWindow("cfg-1", true);
            insertTask("task-1", "input-ref-1");
            insertAttempt("a-1", "task-1", "corr-1", "SINGLE", "worker-1", "cfg-1", 1, 100L, "BOGUS");
        });
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() {
        assertThrows(SQLException.class, () -> {
            insertConfigWindow("cfg-1", true);
            insertTask("task-1", "input-ref-1");
            insertAttempt("a-1", "task-1", "corr-1", "SINGLE", "worker-1", "cfg-1", 1, 100L, "COMPLETED");
            insertAttempt("a-2", "task-1", "corr-2", "SINGLE", "worker-2", "cfg-1", 1, 200L, "COMPLETED");
        });
    }

    private void insertConfigWindow(String version, boolean complete) throws SQLException {
        Timestamp opened = Timestamp.valueOf("2026-11-29 22:00:00");
        Timestamp closed = complete ? Timestamp.valueOf("2026-11-29 23:00:00") : null;
        try (var ps = connection.prepareStatement(
                "INSERT INTO measurement_config_window (config_version, opened_at, closed_at, description) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, version);
            ps.setTimestamp(2, opened);
            ps.setTimestamp(3, closed);
            ps.setString(4, "test window");
            ps.executeUpdate();
        }
    }

    private void insertTask(String taskId, String inputRef) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO measurement_task_identity (task_id, task_input_ref, created_at) VALUES (?, ?, ?)")) {
            ps.setString(1, taskId);
            ps.setString(2, inputRef);
            ps.setTimestamp(3, Timestamp.valueOf("2026-11-29 22:00:00"));
            ps.executeUpdate();
        }
    }

    private void insertAttempt(String attemptId, String taskId, String correlationId, String arm,
                               String workerId, String configVersion, int attemptNo,
                               long durationMs, String outcome) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO measurement_dispatch_attempt (attempt_id, task_id, correlation_id, arm, "
                        + "worker_id, config_version, attempt_no, started_at, finished_at, duration_ms, outcome) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, attemptId);
            ps.setString(2, taskId);
            ps.setString(3, correlationId);
            ps.setString(4, arm);
            ps.setString(5, workerId);
            ps.setString(6, configVersion);
            ps.setInt(7, attemptNo);
            ps.setTimestamp(8, Timestamp.valueOf("2026-11-29 22:00:00"));
            ps.setTimestamp(9, Timestamp.valueOf("2026-11-29 22:00:01"));
            ps.setLong(10, durationMs);
            ps.setString(11, outcome);
            ps.executeUpdate();
        }
    }
}