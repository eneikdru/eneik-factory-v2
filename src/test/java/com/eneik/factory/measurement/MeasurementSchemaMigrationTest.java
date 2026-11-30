package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
 * Verifies the measurement evidence schema migration against an in-memory H2 database.
 *
 * <p>The test applies the exact production migration file, so a drift between the
 * migration and the expectations below fails here rather than in production.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "/db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:measurement;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            for (String sql : readMigrationStatements()) {
                statement.execute(sql);
            }
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void migrationCreatesAllEvidenceTables() throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT table_name FROM information_schema.tables WHERE table_schema = 'PUBLIC'")) {
            while (rs.next()) {
                tables.add(rs.getString(1).toUpperCase());
            }
        }
        assertTrue(tables.contains("MEASUREMENT_TASK_IDENTITY"), tables.toString());
        assertTrue(tables.contains("MEASUREMENT_CONFIGURATION_WINDOW"), tables.toString());
        assertTrue(tables.contains("MEASUREMENT_DISPATCH_ATTEMPT"), tables.toString());
        assertTrue(tables.contains("MEASUREMENT_AB_RUN"), tables.toString());
        assertTrue(tables.contains("MEASUREMENT_AB_ARM_OUTCOME"), tables.toString());
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("attempt-1", "task-1", "worker-7", "cfg-1", 1, 1234L, "COMPLETED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version "
                             + "FROM measurement_dispatch_attempt WHERE attempt_id = 'attempt-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws SQLException {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("attempt-1", "task-1", "worker-7", "cfg-1", 1, 900L, "FAILED");
        insertAttempt("attempt-2", "task-1", "worker-9", "cfg-1", 2, 800L, "COMPLETED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM measurement_dispatch_attempt WHERE task_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("attempt-a", "task-1", "worker-a", "cfg-1", 1, 500L, "COMPLETED");
        insertAttempt("attempt-b", "task-1", "worker-b", "cfg-1", 2, 600L, "COMPLETED");

        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "INSERT INTO measurement_ab_run "
                            + "(correlation_id, task_input_ref, config_version, started_at) "
                            + "VALUES ('corr-1', 'input-ref-1', 'cfg-1', CURRENT_TIMESTAMP)");
            statement.execute(
                    "INSERT INTO measurement_ab_arm_outcome "
                            + "(correlation_id, arm, attempt_id, outcome) "
                            + "VALUES ('corr-1', 'A', 'attempt-a', 'COMPLETED')");
            statement.execute(
                    "INSERT INTO measurement_ab_arm_outcome "
                            + "(correlation_id, arm, attempt_id, outcome) "
                            + "VALUES ('corr-1', 'B', 'attempt-b', 'COMPLETED')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM measurement_ab_arm_outcome WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT task_input_ref FROM measurement_ab_run WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals("input-ref-1", rs.getString(1));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        insertConfigWindow("cfg-complete", true);
        insertConfigWindow("cfg-open", false);
        insertTask("task-1", "input-ref-1");
        insertAttempt("attempt-1", "task-1", "worker-7", "cfg-complete", 1, 100L, "COMPLETED");
        insertAttempt("attempt-2", "task-1", "worker-8", "cfg-open", 2, 200L, "COMPLETED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT a.attempt_id FROM measurement_dispatch_attempt a "
                             + "JOIN measurement_configuration_window w "
                             + "ON a.config_version = w.config_version "
                             + "WHERE w.is_complete = TRUE")) {
            assertTrue(rs.next());
            assertEquals("attempt-1", rs.getString(1));
            assertTrue(!rs.next(), "only complete configuration windows may be returned");
        }
    }

    @Test
    void attemptRejectsUnknownOutcome() throws SQLException {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        assertThrows(SQLException.class,
                () -> insertAttempt("attempt-1", "task-1", "worker-7", "cfg-1", 1, 10L, "MAYBE"));
    }

    @Test
    void attemptRejectsDuplicateOrdinalForSameTask() throws SQLException {
        insertConfigWindow("cfg-1", true);
        insertTask("task-1", "input-ref-1");
        insertAttempt("attempt-1", "task-1", "worker-7", "cfg-1", 1, 10L, "FAILED");
        assertThrows(SQLException.class,
                () -> insertAttempt("attempt-2", "task-1", "worker-8", "cfg-1", 1, 20L, "COMPLETED"));
    }

    private void insertConfigWindow(String configVersion, boolean complete) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO measurement_configuration_window "
                        + "(config_version, window_started_at, window_closed_at, is_complete) "
                        + "VALUES (?, CURRENT_TIMESTAMP, ?, ?)")) {
            ps.setString(1, configVersion);
            if (complete) {
                ps.setTimestamp(2, new java.sql.Timestamp(System.currentTimeMillis()));
            } else {
                ps.setTimestamp(2, null);
            }
            ps.setBoolean(3, complete);
            ps.executeUpdate();
        }
    }

    private void insertTask(String taskId, String inputRef) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO measurement_task_identity (task_id, task_input_ref) VALUES (?, ?)")) {
            ps.setString(1, taskId);
            ps.setString(2, inputRef);
            ps.executeUpdate();
        }
    }

    private void insertAttempt(String attemptId, String taskId, String workerId, String configVersion,
                               int ordinal, Long durationMs, String outcome) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO measurement_dispatch_attempt "
                        + "(attempt_id, task_id, worker_id, config_version, attempt_ordinal, "
                        + "started_at, finished_at, duration_ms, outcome) "
                        + "VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?, ?)")) {
            ps.setString(1, attemptId);
            ps.setString(2, taskId);
            ps.setString(3, workerId);
            ps.setString(4, configVersion);
            ps.setInt(5, ordinal);
            if (durationMs == null) {
                ps.setNull(6, java.sql.Types.BIGINT);
            } else {
                ps.setLong(6, durationMs);
            }
            ps.setString(7, outcome);
            ps.executeUpdate();
        }
    }

    private List<String> readMigrationStatements() throws IOException {
        try (InputStream in = getClass().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(in, "migration resource must exist: " + MIGRATION_RESOURCE);
            String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            List<String> statements = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            for (String line : sql.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                current.append(line).append('\n');
                if (trimmed.endsWith(";")) {
                    statements.add(current.toString());
                    current.setLength(0);
                }
            }
            return statements;
        }
    }
}
