package com.eneik.factory.data;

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
 * Verifies the measurement evidence schema: dispatch attempts carry worker id,
 * duration, outcome and configuration version; A/B arms share a correlation id
 * and task input reference; requeued attempts share one task identity; and
 * calibration reads only complete configuration windows.
 */
class MeasurementEvidenceSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE dispatch_attempt ("
                + "attempt_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "task_identity VARCHAR(128) NOT NULL,"
                + "correlation_id VARCHAR(128) NOT NULL,"
                + "worker_id VARCHAR(128) NOT NULL,"
                + "config_version VARCHAR(64) NOT NULL,"
                + "outcome VARCHAR(32) NOT NULL,"
                + "duration_millis BIGINT NOT NULL,"
                + "attempt_number INTEGER NOT NULL,"
                + "recorded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "CONSTRAINT dispatch_attempt_outcome_chk CHECK (outcome IN ('SUCCEEDED','FAILED','CANCELLED')),"
                + "CONSTRAINT dispatch_attempt_duration_chk CHECK (duration_millis >= 0),"
                + "CONSTRAINT dispatch_attempt_number_chk CHECK (attempt_number >= 1))");
            st.execute("CREATE TABLE ab_arm_outcome ("
                + "arm_outcome_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "correlation_id VARCHAR(128) NOT NULL,"
                + "task_input_ref VARCHAR(256) NOT NULL,"
                + "arm VARCHAR(16) NOT NULL,"
                + "worker_id VARCHAR(128) NOT NULL,"
                + "config_version VARCHAR(64) NOT NULL,"
                + "outcome VARCHAR(32) NOT NULL,"
                + "duration_millis BIGINT NOT NULL,"
                + "recorded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "CONSTRAINT ab_arm_outcome_arm_chk CHECK (arm IN ('A','B')),"
                + "CONSTRAINT ab_arm_outcome_outcome_chk CHECK (outcome IN ('SUCCEEDED','FAILED','CANCELLED')),"
                + "CONSTRAINT ab_arm_outcome_duration_chk CHECK (duration_millis >= 0),"
                + "CONSTRAINT ab_arm_outcome_unique_arm UNIQUE (correlation_id, arm))");
            st.execute("CREATE TABLE config_window ("
                + "config_version VARCHAR(64) PRIMARY KEY,"
                + "opened_at TIMESTAMP NOT NULL,"
                + "closed_at TIMESTAMP NULL,"
                + "CONSTRAINT config_window_order_chk CHECK (closed_at IS NULL OR closed_at >= opened_at))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO dispatch_attempt "
                + "(task_identity, correlation_id, worker_id, config_version, outcome, duration_millis, attempt_number) "
                + "VALUES ('task-1', 'corr-1', 'worker-7', 'cfg-2026-11', 'SUCCEEDED', 1234, 1)");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT worker_id, duration_millis, outcome, config_version FROM dispatch_attempt")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_millis"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals("cfg-2026-11", rs.getString("config_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputRef() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO ab_arm_outcome "
                + "(correlation_id, task_input_ref, arm, worker_id, config_version, outcome, duration_millis) "
                + "VALUES ('corr-ab-1', 'input-ref-42', 'A', 'worker-1', 'cfg-2026-11', 'SUCCEEDED', 900)");
            st.execute("INSERT INTO ab_arm_outcome "
                + "(correlation_id, task_input_ref, arm, worker_id, config_version, outcome, duration_millis) "
                + "VALUES ('corr-ab-1', 'input-ref-42', 'B', 'worker-2', 'cfg-2026-11', 'FAILED', 1100)");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                     + "FROM ab_arm_outcome WHERE correlation_id = 'corr-ab-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("arms"));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO ab_arm_outcome "
                + "(correlation_id, task_input_ref, arm, worker_id, config_version, outcome, duration_millis) "
                + "VALUES ('corr-ab-2', 'input-ref-9', 'A', 'worker-1', 'cfg-2026-11', 'SUCCEEDED', 500)");
        }
        assertThrows(SQLException.class, () -> {
            try (Statement st = connection.createStatement()) {
                st.execute("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, task_input_ref, arm, worker_id, config_version, outcome, duration_millis) "
                    + "VALUES ('corr-ab-2', 'input-ref-9', 'A', 'worker-3', 'cfg-2026-11', 'FAILED', 700)");
            }
        });
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO dispatch_attempt "
                + "(task_identity, correlation_id, worker_id, config_version, outcome, duration_millis, attempt_number) "
                + "VALUES ('task-9', 'corr-9a', 'worker-1', 'cfg-2026-11', 'FAILED', 400, 1)");
            st.execute("INSERT INTO dispatch_attempt "
                + "(task_identity, correlation_id, worker_id, config_version, outcome, duration_millis, attempt_number) "
                + "VALUES ('task-9', 'corr-9b', 'worker-2', 'cfg-2026-11', 'SUCCEEDED', 800, 2)");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT COUNT(*) AS attempts FROM dispatch_attempt WHERE task_identity = 'task-9'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO config_window (config_version, opened_at, closed_at) "
                + "VALUES ('cfg-closed', TIMESTAMP '2026-11-01 00:00:00', TIMESTAMP '2026-11-15 00:00:00')");
            st.execute("INSERT INTO config_window (config_version, opened_at, closed_at) "
                + "VALUES ('cfg-open', TIMESTAMP '2026-11-16 00:00:00', NULL)");
            st.execute("INSERT INTO dispatch_attempt "
                + "(task_identity, correlation_id, worker_id, config_version, outcome, duration_millis, attempt_number, recorded_at) "
                + "VALUES ('task-c1', 'corr-c1', 'worker-1', 'cfg-closed', 'SUCCEEDED', 100, 1, TIMESTAMP '2026-11-05 10:00:00')");
            st.execute("INSERT INTO dispatch_attempt "
                + "(task_identity, correlation_id, worker_id, config_version, outcome, duration_millis, attempt_number, recorded_at) "
                + "VALUES ('task-c2', 'corr-c2', 'worker-2', 'cfg-open', 'SUCCEEDED', 200, 1, TIMESTAMP '2026-11-20 10:00:00')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                 "SELECT d.config_version FROM dispatch_attempt d "
                     + "JOIN config_window w ON w.config_version = d.config_version "
                     + "WHERE w.closed_at IS NOT NULL "
                     + "AND d.recorded_at >= w.opened_at AND d.recorded_at <= w.closed_at")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString("config_version"));
            assertTrue(!rs.next(), "only closed-window evidence may be returned");
        }
    }
}
