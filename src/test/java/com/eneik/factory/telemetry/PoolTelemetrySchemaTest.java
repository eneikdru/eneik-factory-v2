package com.eneik.factory.telemetry;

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
 * Focused schema verification for the pool telemetry evidence baseline.
 * Runs the migration body against an in-memory H2 database in PostgreSQL mode
 * and asserts the constraints that encode the acceptance criteria.
 */
class PoolTelemetrySchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__pool_telemetry_evidence_baseline.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:telemetry;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE DOMAIN IF NOT EXISTS TIMESTAMPTZ AS TIMESTAMP WITH TIME ZONE");
        }
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statement.execute(trimmed);
            }
        }
    }

    private void insertDispatch(String taskIdentity, int attemptNo, String workerId, String outcome) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(String.format(
                    "INSERT INTO pool_dispatch_record (task_identity, attempt_no, correlation_id, worker_id, outcome, "
                            + "duration_ms, config_version, config_window_id, task_input_ref, started_at, finished_at) "
                            + "VALUES ('%s', %d, 'corr-1', '%s', '%s', 1200, 'cfg-7', 'win-1', 'input-abc', "
                            + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')",
                    taskIdentity, attemptNo, workerId, outcome));
        }
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        insertDispatch("task-1", 1, "worker-a", "COMPLETED");
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM pool_dispatch_record")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptLinksToSameTaskIdentity() throws Exception {
        insertDispatch("task-1", 1, "worker-a", "FAILED");
        insertDispatch("task-1", 2, "worker-b", "COMPLETED");
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM pool_dispatch_record WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void duplicateAttemptForSameTaskIsRejected() throws Exception {
        insertDispatch("task-1", 1, "worker-a", "FAILED");
        assertThrows(SQLException.class, () -> insertDispatch("task-1", 1, "worker-b", "COMPLETED"));
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputRef() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ab_run_outcome (correlation_id, arm, task_input_ref, worker_id, outcome, "
                    + "duration_ms, config_version, config_window_id, recorded_at) VALUES "
                    + "('corr-9', 'CONTROL', 'input-xyz', 'worker-a', 'COMPLETED', 900, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
            statement.execute("INSERT INTO ab_run_outcome (correlation_id, arm, task_input_ref, worker_id, outcome, "
                    + "duration_ms, config_version, config_window_id, recorded_at) VALUES "
                    + "('corr-9', 'TREATMENT', 'input-xyz', 'worker-b', 'COMPLETED', 800, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) FROM ab_run_outcome WHERE correlation_id = 'corr-9'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ab_run_outcome (correlation_id, arm, task_input_ref, worker_id, outcome, "
                    + "duration_ms, config_version, config_window_id, recorded_at) VALUES "
                    + "('corr-9', 'CONTROL', 'input-xyz', 'worker-a', 'COMPLETED', 900, 'cfg-7', 'win-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00')");
        }
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO ab_run_outcome (correlation_id, arm, task_input_ref, worker_id, outcome, "
                        + "duration_ms, config_version, config_window_id, recorded_at) VALUES "
                        + "('corr-9', 'CONTROL', 'input-xyz', 'worker-c', 'FAILED', 100, 'cfg-7', 'win-1', "
                        + "TIMESTAMP '2026-11-29 10:00:00+00')");
            }
        });
    }

    @Test
    void calibrationQueryFiltersByConfigWindow() throws Exception {
        insertDispatch("task-1", 1, "worker-a", "COMPLETED");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_record (task_identity, attempt_no, correlation_id, worker_id, "
                    + "outcome, duration_ms, config_version, config_window_id, task_input_ref, started_at, finished_at) "
                    + "VALUES ('task-2', 1, 'corr-2', 'worker-b', 'COMPLETED', 500, 'cfg-8', 'win-2', 'input-def', "
                    + "TIMESTAMP '2026-11-29 11:00:00+00', TIMESTAMP '2026-11-29 11:00:01+00')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM pool_dispatch_record WHERE config_window_id = 'win-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }
}
