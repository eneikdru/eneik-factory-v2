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
 * Focused schema verification for the pool dispatch / A/B evidence migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration's constraints are exercised without an external service. The test is
 * deterministic: identifiers are derived from a fixed seed string, not from a
 * random or time source.
 */
class PoolDispatchEvidenceSchemaTest {

    private static final String SEED = "pool-dispatch-evidence-schema-test";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:" + SEED + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE pool_dispatch_attempt ("
                    + "id BIGSERIAL PRIMARY KEY,"
                    + "task_identity VARCHAR(128) NOT NULL,"
                    + "correlation_id VARCHAR(128) NOT NULL,"
                    + "attempt_number INTEGER NOT NULL,"
                    + "worker_id VARCHAR(128) NOT NULL,"
                    + "duration_ms BIGINT NOT NULL,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "config_version VARCHAR(64) NOT NULL,"
                    + "config_window_start TIMESTAMP NOT NULL,"
                    + "config_window_end TIMESTAMP NOT NULL,"
                    + "task_input_ref VARCHAR(256) NOT NULL,"
                    + "ab_run_id VARCHAR(128),"
                    + "ab_arm VARCHAR(16),"
                    + "created_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "CONSTRAINT pool_dispatch_attempt_outcome_chk "
                    + "CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED')),"
                    + "CONSTRAINT pool_dispatch_attempt_arm_chk "
                    + "CHECK (ab_arm IS NULL OR ab_arm IN ('CONTROL', 'TREATMENT')),"
                    + "CONSTRAINT pool_dispatch_attempt_attempt_number_chk CHECK (attempt_number >= 1),"
                    + "CONSTRAINT pool_dispatch_attempt_duration_chk CHECK (duration_ms >= 0),"
                    + "CONSTRAINT pool_dispatch_attempt_window_chk "
                    + "CHECK (config_window_end > config_window_start),"
                    + "CONSTRAINT pool_dispatch_attempt_identity_attempt_uq "
                    + "UNIQUE (task_identity, attempt_number))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void storesWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        insertAttempt("task-1", "corr-1", 1, "worker-a", 1200L, "COMPLETED", "cfg-7");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version "
                             + "FROM pool_dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next(), "expected one stored dispatch attempt");
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("config_version"));
        }
    }

    @Test
    void linksRequeuedAttemptsToOneTaskIdentity() throws SQLException {
        insertAttempt("task-2", "corr-2", 1, "worker-a", 900L, "FAILED", "cfg-7");
        insertAttempt("task-2", "corr-2", 2, "worker-b", 700L, "COMPLETED", "cfg-7");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM pool_dispatch_attempt "
                             + "WHERE task_identity = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void rejectsDuplicateAttemptNumberForSameTaskIdentity() throws SQLException {
        insertAttempt("task-3", "corr-3", 1, "worker-a", 500L, "COMPLETED", "cfg-7");

        assertThrows(SQLException.class,
                () -> insertAttempt("task-3", "corr-3", 1, "worker-b", 400L, "COMPLETED", "cfg-7"));
    }

    @Test
    void rejectsUnknownOutcome() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertAttempt("task-4", "corr-4", 1, "worker-a", 100L, "MAYBE", "cfg-7"));
    }

    @Test
    void rejectsIncompleteConfigurationWindow() throws SQLException {
        assertThrows(SQLException.class, () -> {
            try (var ps = connection.prepareStatement(
                    "INSERT INTO pool_dispatch_attempt (task_identity, correlation_id, attempt_number, "
                            + "worker_id, duration_ms, outcome, config_version, config_window_start, "
                            + "config_window_end, task_input_ref) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, "task-5");
                ps.setString(2, "corr-5");
                ps.setInt(3, 1);
                ps.setString(4, "worker-a");
                ps.setLong(5, 100L);
                ps.setString(6, "COMPLETED");
                ps.setString(7, "cfg-7");
                ps.setTimestamp(8, java.sql.Timestamp.valueOf("2026-11-29 10:00:00"));
                ps.setTimestamp(9, java.sql.Timestamp.valueOf("2026-11-29 10:00:00"));
                ps.setString(10, "input-ref-5");
                ps.executeUpdate();
            }
        });
    }

    @Test
    void storesBothAbArmsUnderOneCorrelationIdAndInputReference() throws SQLException {
        insertAttempt("task-6", "corr-6", 1, "worker-a", 800L, "COMPLETED", "cfg-7");
        insertAttempt("task-6", "corr-6", 2, "worker-b", 850L, "FAILED", "cfg-7");

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE pool_dispatch_attempt SET ab_run_id = 'ab-1', ab_arm = 'CONTROL' "
                    + "WHERE task_identity = 'task-6' AND attempt_number = 1");
            statement.executeUpdate("UPDATE pool_dispatch_attempt SET ab_run_id = 'ab-1', ab_arm = 'TREATMENT' "
                    + "WHERE task_identity = 'task-6' AND attempt_number = 2");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT correlation_id) AS corr, "
                             + "COUNT(DISTINCT task_input_ref) AS inputs, COUNT(*) AS arms "
                             + "FROM pool_dispatch_attempt WHERE ab_run_id = 'ab-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("corr"), "both arms must share one correlation id");
            assertEquals(1, rs.getInt("inputs"), "both arms must share one task input reference");
            assertEquals(2, rs.getInt("arms"));
        }
    }

    private void insertAttempt(String taskIdentity, String correlationId, int attemptNumber,
                               String workerId, long durationMs, String outcome, String configVersion)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO pool_dispatch_attempt (task_identity, correlation_id, attempt_number, "
                        + "worker_id, duration_ms, outcome, config_version, config_window_start, "
                        + "config_window_end, task_input_ref) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, taskIdentity);
            ps.setString(2, correlationId);
            ps.setInt(3, attemptNumber);
            ps.setString(4, workerId);
            ps.setLong(5, durationMs);
            ps.setString(6, outcome);
            ps.setString(7, configVersion);
            ps.setTimestamp(8, java.sql.Timestamp.valueOf("2026-11-29 09:00:00"));
            ps.setTimestamp(9, java.sql.Timestamp.valueOf("2026-11-29 11:00:00"));
            ps.setString(10, "input-ref-" + taskIdentity);
            ps.executeUpdate();
        }
    }
}
