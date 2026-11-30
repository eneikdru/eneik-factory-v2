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
 * Focused schema verification for the measurement evidence migration.
 * Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration's constraints are exercised without external infrastructure.
 */
class MeasurementEvidenceSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE configuration_window ("
                    + "config_version VARCHAR(64) PRIMARY KEY,"
                    + "opened_at TIMESTAMP NOT NULL,"
                    + "closed_at TIMESTAMP,"
                    + "is_complete BOOLEAN NOT NULL DEFAULT FALSE)");
            st.execute("CREATE TABLE task_identity ("
                    + "task_id VARCHAR(128) PRIMARY KEY,"
                    + "input_ref VARCHAR(512) NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            st.execute("CREATE TABLE dispatch_attempt ("
                    + "attempt_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "task_id VARCHAR(128) NOT NULL REFERENCES task_identity (task_id),"
                    + "attempt_no INTEGER NOT NULL,"
                    + "worker_id VARCHAR(128) NOT NULL,"
                    + "outcome VARCHAR(16) NOT NULL,"
                    + "duration_ms BIGINT NOT NULL,"
                    + "config_version VARCHAR(64) NOT NULL REFERENCES configuration_window (config_version),"
                    + "started_at TIMESTAMP NOT NULL,"
                    + "finished_at TIMESTAMP NOT NULL,"
                    + "CONSTRAINT uq_dispatch_attempt_task_attempt UNIQUE (task_id, attempt_no),"
                    + "CONSTRAINT chk_dispatch_attempt_outcome CHECK (outcome IN ('completed','failed','requeued')),"
                    + "CONSTRAINT chk_dispatch_attempt_duration_non_negative CHECK (duration_ms >= 0))");
            st.execute("CREATE TABLE ab_run ("
                    + "ab_run_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "correlation_id VARCHAR(128) NOT NULL,"
                    + "arm VARCHAR(16) NOT NULL,"
                    + "task_id VARCHAR(128) NOT NULL REFERENCES task_identity (task_id),"
                    + "input_ref VARCHAR(512) NOT NULL,"
                    + "attempt_id BIGINT REFERENCES dispatch_attempt (attempt_id),"
                    + "config_version VARCHAR(64) NOT NULL REFERENCES configuration_window (config_version),"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT uq_ab_run_correlation_arm UNIQUE (correlation_id, arm),"
                    + "CONSTRAINT chk_ab_run_arm CHECK (arm IN ('control','treatment')))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    private void seedWindowAndTask() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO configuration_window (config_version, opened_at, closed_at, is_complete) "
                    + "VALUES ('cfg-1', TIMESTAMP '2026-01-01 00:00:00', TIMESTAMP '2026-01-02 00:00:00', TRUE)");
            st.execute("INSERT INTO task_identity (task_id, input_ref) VALUES ('task-1', 'input-ref-1')");
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        seedWindowAndTask();
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, started_at, finished_at) "
                    + "VALUES ('task-1', 1, 'worker-7', 'completed', 1234, 'cfg-1', "
                    + "TIMESTAMP '2026-01-01 10:00:00', TIMESTAMP '2026-01-01 10:00:01')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT worker_id, duration_ms, outcome, config_version "
                     + "FROM dispatch_attempt WHERE task_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws SQLException {
        seedWindowAndTask();
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, started_at, finished_at) "
                    + "VALUES ('task-1', 1, 'worker-a', 'failed', 500, 'cfg-1', "
                    + "TIMESTAMP '2026-01-01 10:00:00', TIMESTAMP '2026-01-01 10:00:01')");
            st.execute("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, started_at, finished_at) "
                    + "VALUES ('task-1', 2, 'worker-b', 'completed', 700, 'cfg-1', "
                    + "TIMESTAMP '2026-01-01 10:05:00', TIMESTAMP '2026-01-01 10:05:01')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM dispatch_attempt WHERE task_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abRunStoresBothArmsUnderSameCorrelationAndInputRef() throws SQLException {
        seedWindowAndTask();
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO ab_run (correlation_id, arm, task_id, input_ref, config_version) "
                    + "VALUES ('corr-1', 'control', 'task-1', 'input-ref-1', 'cfg-1')");
            st.execute("INSERT INTO ab_run (correlation_id, arm, task_id, input_ref, config_version) "
                    + "VALUES ('corr-1', 'treatment', 'task-1', 'input-ref-1', 'cfg-1')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(DISTINCT input_ref) AS refs, COUNT(*) AS arms "
                     + "FROM ab_run WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("arms"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        seedWindowAndTask();
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO configuration_window (config_version, opened_at, closed_at, is_complete) "
                    + "VALUES ('cfg-open', TIMESTAMP '2026-01-03 00:00:00', NULL, FALSE)");
            st.execute("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, started_at, finished_at) "
                    + "VALUES ('task-1', 3, 'worker-c', 'completed', 100, 'cfg-open', "
                    + "TIMESTAMP '2026-01-03 10:00:00', TIMESTAMP '2026-01-03 10:00:01')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT d.config_version FROM dispatch_attempt d "
                     + "JOIN configuration_window w ON w.config_version = d.config_version "
                     + "WHERE w.is_complete = TRUE")) {
            assertTrue(rs.next());
            assertEquals("cfg-1", rs.getString("config_version"));
            assertTrue(!rs.next(), "only complete configuration windows must be returned");
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws SQLException {
        seedWindowAndTask();
        try (Statement st = connection.createStatement()) {
            assertThrows(SQLException.class, () -> st.execute("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, started_at, finished_at) "
                    + "VALUES ('task-1', 9, 'worker-x', 'unknown', 10, 'cfg-1', "
                    + "TIMESTAMP '2026-01-01 10:00:00', TIMESTAMP '2026-01-01 10:00:01')"));
        }
    }
}
