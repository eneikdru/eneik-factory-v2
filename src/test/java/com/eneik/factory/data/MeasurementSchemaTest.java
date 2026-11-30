package com.eneik.factory.data;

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
 * Focused schema verification for the measurement evidence baseline.
 * Runs the migration against an in-memory H2 database in PostgreSQL mode.
 */
class MeasurementSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        try (Statement st = connection.createStatement()) {
            st.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223435304__measurement_evidence_baseline.sql'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, config_window_id, started_at, finished_at) "
                    + "VALUES ('task-1', 1, 'worker-a', 'completed', 1200, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01.2+00')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM dispatch_attempt WHERE task_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, config_window_id, started_at, finished_at) "
                    + "VALUES ('task-2', 1, 'worker-a', 'failed', 500, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:00.5+00')");
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, config_window_id, started_at, finished_at) "
                    + "VALUES ('task-2', 2, 'worker-b', 'completed', 800, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:01:00+00', TIMESTAMP '2026-11-29 10:01:00.8+00')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) AS n FROM dispatch_attempt WHERE task_id = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("n"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO ab_run_arm "
                    + "(correlation_id, arm, task_input_ref, worker_id, outcome, duration_ms, config_version, config_window_id, recorded_at) "
                    + "VALUES ('corr-1', 'control', 'input-sha-abc', 'worker-a', 'completed', 900, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
            st.executeUpdate("INSERT INTO ab_run_arm "
                    + "(correlation_id, arm, task_input_ref, worker_id, outcome, duration_ms, config_version, config_window_id, recorded_at) "
                    + "VALUES ('corr-1', 'treatment', 'input-sha-abc', 'worker-b', 'completed', 700, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS n "
                             + "FROM ab_run_arm WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("n"));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO ab_run_arm "
                    + "(correlation_id, arm, task_input_ref, worker_id, outcome, duration_ms, config_version, config_window_id, recorded_at) "
                    + "VALUES ('corr-2', 'control', 'input-sha-xyz', 'worker-a', 'completed', 900, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
        }
        assertThrows(SQLException.class, () -> {
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("INSERT INTO ab_run_arm "
                        + "(correlation_id, arm, task_input_ref, worker_id, outcome, duration_ms, config_version, config_window_id, recorded_at) "
                        + "VALUES ('corr-2', 'control', 'input-sha-xyz', 'worker-c', 'failed', 100, 'cfg-7', 'win-1', "
                        + "TIMESTAMP '2026-11-29 10:00:00+00')");
            }
        });
    }

    @Test
    void calibrationEvidenceReturnsOnlyCompleteConfigWindows() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO config_window (config_window_id, config_version, opened_at, closed_at) "
                    + "VALUES ('win-closed', 'cfg-7', TIMESTAMP '2026-11-29 09:00:00+00', TIMESTAMP '2026-11-29 11:00:00+00')");
            st.executeUpdate("INSERT INTO config_window (config_window_id, config_version, opened_at, closed_at) "
                    + "VALUES ('win-open', 'cfg-8', TIMESTAMP '2026-11-29 11:00:00+00', NULL)");
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, config_window_id, started_at, finished_at) "
                    + "VALUES ('task-3', 1, 'worker-a', 'completed', 400, 'cfg-7', 'win-closed', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:00.4+00')");
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, config_window_id, started_at, finished_at) "
                    + "VALUES ('task-4', 1, 'worker-b', 'completed', 600, 'cfg-8', 'win-open', "
                    + "TIMESTAMP '2026-11-29 12:00:00+00', TIMESTAMP '2026-11-29 12:00:00.6+00')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT subject_ref FROM calibration_evidence ORDER BY subject_ref")) {
            assertTrue(rs.next());
            assertEquals("task-3", rs.getString("subject_ref"));
            assertTrue(!rs.next(), "open configuration window must not appear in calibration evidence");
        }
    }
}
