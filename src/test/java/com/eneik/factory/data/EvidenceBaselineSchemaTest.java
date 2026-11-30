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
 * Focused schema test for the measurement evidence baseline migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class EvidenceBaselineSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_baseline;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
            for (String chunk : sql.split(";")) {
                String trimmed = chunk.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private List<String> columnsOf(String table) throws SQLException {
        List<String> columns = new ArrayList<>();
        try (ResultSet rs = connection.getMetaData().getColumns(null, null, table.toUpperCase(), null)) {
            while (rs.next()) {
                columns.add(rs.getString("COLUMN_NAME").toLowerCase());
            }
        }
        return columns;
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws Exception {
        List<String> columns = columnsOf("dispatch_attempt");
        assertTrue(columns.contains("worker_id"), "worker id must be stored");
        assertTrue(columns.contains("duration_millis"), "duration must be stored");
        assertTrue(columns.contains("outcome"), "outcome must be stored");
        assertTrue(columns.contains("configuration_version"), "configuration version must be stored");
        assertTrue(columns.contains("task_identity"), "task identity must be stored");
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO dispatch_attempt (task_identity, attempt_number, worker_id, "
                    + "duration_millis, outcome, configuration_version, started_at, finished_at) VALUES "
                    + "('task-1', 1, 'worker-a', 1200, 'FAILED', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')");
            statement.execute("INSERT INTO dispatch_attempt (task_identity, attempt_number, worker_id, "
                    + "duration_millis, outcome, configuration_version, started_at, finished_at) VALUES "
                    + "('task-1', 2, 'worker-b', 900, 'COMPLETED', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 10:01:00+00', TIMESTAMP '2026-11-29 10:01:01+00')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1), "both attempts must be linked to one task identity");
        }
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO dispatch_attempt (task_identity, attempt_number, worker_id, "
                    + "duration_millis, outcome, configuration_version, started_at, finished_at) VALUES "
                    + "('task-2', 1, 'worker-a', 10, 'COMPLETED', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 10:00:00+00', TIMESTAMP '2026-11-29 10:00:01+00')");
        }
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO dispatch_attempt (task_identity, attempt_number, worker_id, "
                        + "duration_millis, outcome, configuration_version, started_at, finished_at) VALUES "
                        + "('task-2', 1, 'worker-b', 10, 'COMPLETED', 'cfg-1', "
                        + "TIMESTAMP '2026-11-29 10:02:00+00', TIMESTAMP '2026-11-29 10:02:01+00')");
            }
        });
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        long attemptId;
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO dispatch_attempt (task_identity, attempt_number, worker_id, "
                    + "duration_millis, outcome, configuration_version, correlation_id, task_input_ref, "
                    + "started_at, finished_at) VALUES ('task-3', 1, 'worker-a', 10, 'COMPLETED', 'cfg-1', "
                    + "'corr-1', 'input-1', TIMESTAMP '2026-11-29 10:00:00+00', "
                    + "TIMESTAMP '2026-11-29 10:00:01+00')");
            try (ResultSet rs = statement.executeQuery(
                    "SELECT id FROM dispatch_attempt WHERE task_identity = 'task-3'")) {
                assertTrue(rs.next());
                attemptId = rs.getLong(1);
            }
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, "
                    + "dispatch_attempt_id, outcome, score, configuration_version, recorded_at) VALUES "
                    + "('corr-1', 'CONTROL', 'input-1', " + attemptId + ", 'COMPLETED', 0.5, 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 10:05:00+00')");
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, "
                    + "dispatch_attempt_id, outcome, score, configuration_version, recorded_at) VALUES "
                    + "('corr-1', 'TREATMENT', 'input-1', " + attemptId + ", 'COMPLETED', 0.75, 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 10:05:00+00')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(DISTINCT task_input_ref) "
                     + "FROM ab_arm_outcome WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1), "both arms must reference the identical task input");
        }
    }

    @Test
    void calibrationWindowExposesCompletenessFlag() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO calibration_window (configuration_version, window_start, "
                    + "window_end, complete) VALUES ('cfg-1', TIMESTAMP '2026-11-29 00:00:00+00', "
                    + "TIMESTAMP '2026-11-30 00:00:00+00', TRUE)");
            statement.execute("INSERT INTO calibration_window (configuration_version, window_start, "
                    + "window_end, complete) VALUES ('cfg-2', TIMESTAMP '2026-11-30 00:00:00+00', "
                    + "TIMESTAMP '2026-12-01 00:00:00+00', FALSE)");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM calibration_window WHERE complete = TRUE")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1), "only complete configuration windows are returned");
        }
    }
}
