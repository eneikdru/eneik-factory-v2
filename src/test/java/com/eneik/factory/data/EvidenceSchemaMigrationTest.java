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
 * Focused verification of the evidence-baseline schema: dispatch attempts carry
 * worker id, duration, outcome and the configuration version in force; A/B arms
 * share one correlation id and one task input reference; requeued attempts link
 * to one task identity; calibration queries can restrict to complete windows.
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "/db/migration/V20261129223435304__evidence_baseline_dispatch_and_ab_outcomes.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:" + MIGRATION_RESOURCE + "'");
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
        insertConfigWindow("cfg-1", "2026-01-01 00:00:00+00", null);
        insertDispatchAttempt("task-a", 1, "worker-7", "cfg-1", "completed", 1234L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM dispatch_attempt")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        insertConfigWindow("cfg-1", "2026-01-01 00:00:00+00", null);
        insertDispatchAttempt("task-b", 1, "worker-1", "cfg-1", "failed", 500L);
        insertDispatchAttempt("task-b", 2, "worker-2", "cfg-1", "completed", 800L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM dispatch_attempt WHERE task_identity = 'task-b'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }

        assertThrows(SQLException.class,
                () -> insertDispatchAttempt("task-b", 2, "worker-3", "cfg-1", "completed", 10L));
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        insertConfigWindow("cfg-1", "2026-01-01 00:00:00+00", null);
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ab_run (correlation_id, task_input_ref, config_version, created_at) "
                    + "VALUES ('corr-1', 'input-ref-9', 'cfg-1', TIMESTAMP WITH TIME ZONE '2026-01-02 00:00:00+00')");
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, worker_id, outcome, duration_ms, recorded_at) "
                    + "VALUES ('corr-1', 'control', 'worker-1', 'completed', 100, TIMESTAMP WITH TIME ZONE '2026-01-02 00:01:00+00')");
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, worker_id, outcome, duration_ms, recorded_at) "
                    + "VALUES ('corr-1', 'treatment', 'worker-2', 'failed', 200, TIMESTAMP WITH TIME ZONE '2026-01-02 00:02:00+00')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT r.task_input_ref, COUNT(o.id) FROM ab_run r "
                             + "JOIN ab_arm_outcome o ON o.correlation_id = r.correlation_id "
                             + "WHERE r.correlation_id = 'corr-1' GROUP BY r.task_input_ref")) {
            assertTrue(rs.next());
            assertEquals("input-ref-9", rs.getString(1));
            assertEquals(2, rs.getInt(2));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigWindows() throws Exception {
        insertConfigWindow("cfg-open", "2026-01-01 00:00:00+00", null);
        insertConfigWindow("cfg-closed", "2026-01-01 00:00:00+00", "2026-02-01 00:00:00+00");
        insertDispatchAttempt("task-c", 1, "worker-1", "cfg-open", "completed", 10L);
        insertDispatchAttempt("task-d", 1, "worker-2", "cfg-closed", "completed", 20L);

        List<String> versions = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT DISTINCT d.config_version FROM dispatch_attempt d "
                             + "JOIN config_window w ON w.config_version = d.config_version "
                             + "WHERE w.closed_at IS NOT NULL ORDER BY d.config_version")) {
            while (rs.next()) {
                versions.add(rs.getString(1));
            }
        }
        assertEquals(List.of("cfg-closed"), versions);
    }

    private void insertConfigWindow(String version, String openedAt, String closedAt) throws SQLException {
        String sql = closedAt == null
                ? "INSERT INTO config_window (config_version, opened_at, closed_at) VALUES ('" + version
                        + "', TIMESTAMP WITH TIME ZONE '" + openedAt + "', NULL)"
                : "INSERT INTO config_window (config_version, opened_at, closed_at) VALUES ('" + version
                        + "', TIMESTAMP WITH TIME ZONE '" + openedAt + "', TIMESTAMP WITH TIME ZONE '" + closedAt + "')";
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void insertDispatchAttempt(String taskIdentity, int attemptNo, String workerId,
                                       String configVersion, String outcome, long durationMs) throws SQLException {
        String sql = "INSERT INTO dispatch_attempt (task_identity, attempt_no, worker_id, config_version, "
                + "outcome, duration_ms, started_at, finished_at) VALUES ('" + taskIdentity + "', " + attemptNo
                + ", '" + workerId + "', '" + configVersion + "', '" + outcome + "', " + durationMs
                + ", TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00', "
                + "TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:01+00')";
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
