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
 * Focused schema verification for the measurement-storage migration.
 *
 * <p>Runs the migration against an in-memory H2 database and asserts the
 * acceptance-criteria invariants: dispatch attempts carry worker id, duration,
 * outcome and configuration version; A/B arms share a correlation id and input
 * reference; requeued attempts share one task identity; and calibration can
 * filter to complete configuration windows.
 */
class MeasurementSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:measurement;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223435304__measurement_storage.sql'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        insertTask("task-1", "input-ref-1");
        insertAttempt("task-1", "worker-a", 120L, "COMPLETED", "cfg-1", 1);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT worker_id, duration_ms, outcome, configuration_version "
                     + "FROM dispatch_attempt WHERE task_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(120L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        insertTask("task-2", "input-ref-2");
        insertAttempt("task-2", "worker-a", 50L, "FAILED", "cfg-1", 1);
        insertAttempt("task-2", "worker-b", 70L, "COMPLETED", "cfg-1", 2);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT COUNT(*) FROM dispatch_attempt WHERE task_id = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws Exception {
        insertTask("task-3", "input-ref-3");
        insertAbRun("corr-1", "A", "task-3", "input-ref-3", "worker-a", "COMPLETED", "cfg-1");
        insertAbRun("corr-1", "B", "task-3", "input-ref-3", "worker-b", "FAILED", "cfg-1");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT COUNT(DISTINCT input_ref) FROM ab_run WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws Exception {
        insertTask("task-4", "input-ref-4");
        insertAbRun("corr-2", "A", "task-4", "input-ref-4", "worker-a", "COMPLETED", "cfg-1");
        assertThrows(SQLException.class,
            () -> insertAbRun("corr-2", "A", "task-4", "input-ref-4", "worker-b", "FAILED", "cfg-1"));
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws Exception {
        insertTask("task-5", "input-ref-5");
        insertAttempt("task-5", "worker-a", 10L, "COMPLETED", "cfg-complete", 1);
        insertAttempt("task-5", "worker-b", 20L, "COMPLETED", "cfg-open", 2);
        insertWindow("cfg-complete", "2026-01-01 00:00:00", "2026-01-02 00:00:00", true);
        insertWindow("cfg-open", "2026-01-01 00:00:00", "2026-01-02 00:00:00", false);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT DISTINCT a.configuration_version FROM dispatch_attempt a "
                     + "JOIN configuration_window w "
                     + "ON a.configuration_version = w.configuration_version "
                     + "WHERE w.is_complete = TRUE")) {
            assertTrue(rs.next());
            assertEquals("cfg-complete", rs.getString(1));
            assertTrue(!rs.next());
        }
    }

    private void insertTask(String taskId, String inputRef) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO task_identity (task_id, input_ref) VALUES ('"
                + taskId + "', '" + inputRef + "')");
        }
    }

    private void insertAttempt(String taskId, String workerId, long durationMs, String outcome,
                               String configVersion, int attemptNo) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO dispatch_attempt "
                + "(task_id, worker_id, duration_ms, outcome, configuration_version, attempt_no) "
                + "VALUES ('" + taskId + "', '" + workerId + "', " + durationMs + ", '"
                + outcome + "', '" + configVersion + "', " + attemptNo + ")");
        }
    }

    private void insertAbRun(String correlationId, String arm, String taskId, String inputRef,
                             String workerId, String outcome, String configVersion) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO ab_run "
                + "(correlation_id, arm, task_id, input_ref, worker_id, duration_ms, outcome, configuration_version) "
                + "VALUES ('" + correlationId + "', '" + arm + "', '" + taskId + "', '"
                + inputRef + "', '" + workerId + "', 0, '" + outcome + "', '"
                + configVersion + "')");
        }
    }

    private void insertWindow(String configVersion, String start, String end, boolean complete)
            throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO configuration_window "
                + "(configuration_version, window_start, window_end, is_complete) "
                + "VALUES ('" + configVersion + "', '" + start + "', '" + end + "', " + complete + ")");
        }
    }
}
