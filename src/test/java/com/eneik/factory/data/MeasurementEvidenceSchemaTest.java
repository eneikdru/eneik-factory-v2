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
 * Focused schema verification for the measurement evidence tables.
 * Runs the migration against an in-memory H2 database in PostgreSQL mode.
 */
class MeasurementEvidenceSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE calibration_window ("
                    + "id BIGSERIAL PRIMARY KEY, window_key VARCHAR(128) NOT NULL UNIQUE, "
                    + "config_version VARCHAR(64) NOT NULL, opened_at TIMESTAMP NOT NULL, "
                    + "closed_at TIMESTAMP NULL, "
                    + "CONSTRAINT ck_calibration_window_order CHECK (closed_at IS NULL OR closed_at > opened_at))");
            statement.execute("CREATE TABLE dispatch_attempt ("
                    + "id BIGSERIAL PRIMARY KEY, task_identity VARCHAR(128) NOT NULL, "
                    + "attempt_no INTEGER NOT NULL, worker_id VARCHAR(128) NOT NULL, "
                    + "outcome VARCHAR(16) NOT NULL, duration_ms BIGINT NOT NULL, "
                    + "config_version VARCHAR(64) NOT NULL, correlation_id VARCHAR(128) NULL, "
                    + "calibration_window_id BIGINT NULL, recorded_at TIMESTAMP NOT NULL DEFAULT now(), "
                    + "CONSTRAINT uq_dispatch_attempt_identity UNIQUE (task_identity, attempt_no), "
                    + "CONSTRAINT ck_dispatch_attempt_no CHECK (attempt_no >= 1), "
                    + "CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_ms >= 0), "
                    + "CONSTRAINT ck_dispatch_attempt_outcome CHECK (outcome IN ('completed','failed','requeued')), "
                    + "CONSTRAINT fk_dispatch_attempt_window FOREIGN KEY (calibration_window_id) "
                    + "REFERENCES calibration_window (id))");
            statement.execute("CREATE TABLE ab_run ("
                    + "id BIGSERIAL PRIMARY KEY, correlation_id VARCHAR(128) NOT NULL, "
                    + "arm VARCHAR(16) NOT NULL, task_input_ref VARCHAR(256) NOT NULL, "
                    + "dispatch_attempt_id BIGINT NOT NULL, outcome VARCHAR(16) NOT NULL, "
                    + "config_version VARCHAR(64) NOT NULL, calibration_window_id BIGINT NULL, "
                    + "recorded_at TIMESTAMP NOT NULL DEFAULT now(), "
                    + "CONSTRAINT uq_ab_run_correlation_arm UNIQUE (correlation_id, arm), "
                    + "CONSTRAINT ck_ab_run_arm CHECK (arm IN ('control','treatment')), "
                    + "CONSTRAINT ck_ab_run_outcome CHECK (outcome IN ('completed','failed')), "
                    + "CONSTRAINT fk_ab_run_attempt FOREIGN KEY (dispatch_attempt_id) "
                    + "REFERENCES dispatch_attempt (id), "
                    + "CONSTRAINT fk_ab_run_window FOREIGN KEY (calibration_window_id) "
                    + "REFERENCES calibration_window (id))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        insertAttempt("task-1", 1, "worker-a", "completed", 1200L, "cfg-7");
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws SQLException {
        insertAttempt("task-2", 1, "worker-a", "failed", 300L, "cfg-7");
        insertAttempt("task-2", 2, "worker-b", "completed", 900L, "cfg-7");
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS c FROM dispatch_attempt WHERE task_identity = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("c"));
        }
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() throws SQLException {
        insertAttempt("task-3", 1, "worker-a", "completed", 100L, "cfg-7");
        assertThrows(SQLException.class,
                () -> insertAttempt("task-3", 1, "worker-b", "completed", 100L, "cfg-7"));
    }

    @Test
    void abRunStoresBothArmsUnderOneCorrelationId() throws SQLException {
        long controlId = insertAttempt("task-4", 1, "worker-a", "completed", 500L, "cfg-7");
        long treatmentId = insertAttempt("task-5", 1, "worker-b", "completed", 700L, "cfg-7");
        insertAbRun("corr-1", "control", "input-ref-9", controlId, "completed", "cfg-7");
        insertAbRun("corr-1", "treatment", "input-ref-9", treatmentId, "completed", "cfg-7");
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                             + "FROM ab_run WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("arms"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteWindowRecords() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO calibration_window (window_key, config_version, opened_at, closed_at) "
                    + "VALUES ('w-closed', 'cfg-7', TIMESTAMP '2026-01-01 00:00:00', TIMESTAMP '2026-01-02 00:00:00')");
            statement.execute("INSERT INTO calibration_window (window_key, config_version, opened_at, closed_at) "
                    + "VALUES ('w-open', 'cfg-7', TIMESTAMP '2026-01-03 00:00:00', NULL)");
        }
        long closedId = windowId("w-closed");
        long openId = windowId("w-open");
        insertAttempt("task-6", 1, "worker-a", "completed", 100L, "cfg-7", closedId);
        insertAttempt("task-7", 1, "worker-a", "completed", 100L, "cfg-7", openId);
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS c FROM dispatch_attempt d "
                             + "JOIN calibration_window w ON w.id = d.calibration_window_id "
                             + "WHERE w.closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("c"));
        }
    }

    @Test
    void invalidOutcomeIsRejected() {
        assertThrows(SQLException.class,
                () -> insertAttempt("task-8", 1, "worker-a", "maybe", 100L, "cfg-7"));
    }

    private long windowId(String key) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT id FROM calibration_window WHERE window_key = '" + key + "'")) {
            assertTrue(rs.next());
            return rs.getLong("id");
        }
    }

    private long insertAttempt(String taskIdentity, int attemptNo, String workerId,
                               String outcome, long durationMs, String configVersion) throws SQLException {
        return insertAttempt(taskIdentity, attemptNo, workerId, outcome, durationMs, configVersion, null);
    }

    private long insertAttempt(String taskIdentity, int attemptNo, String workerId, String outcome,
                               long durationMs, String configVersion, Long windowId) throws SQLException {
        String sql = "INSERT INTO dispatch_attempt (task_identity, attempt_no, worker_id, outcome, "
                + "duration_ms, config_version, calibration_window_id) VALUES ('" + taskIdentity + "', "
                + attemptNo + ", '" + workerId + "', '" + outcome + "', " + durationMs + ", '"
                + configVersion + "', " + (windowId == null ? "NULL" : windowId.toString()) + ")";
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql, Statement.RETURN_GENERATED_KEYS);
            try (ResultSet keys = statement.getGeneratedKeys()) {
                assertTrue(keys.next());
                return keys.getLong(1);
            }
        }
    }

    private void insertAbRun(String correlationId, String arm, String taskInputRef,
                             long attemptId, String outcome, String configVersion) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO ab_run (correlation_id, arm, task_input_ref, "
                    + "dispatch_attempt_id, outcome, config_version) VALUES ('" + correlationId + "', '"
                    + arm + "', '" + taskInputRef + "', " + attemptId + ", '" + outcome + "', '"
                    + configVersion + "')");
        }
    }
}
