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
 * Verifies the measurement evidence schema: pool dispatch attempts and Shadow A/B arm outcomes
 * are stored with their configuration version, and requeued attempts link to one task identity.
 */
class MeasurementEvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1", "sa", "");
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
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)));
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private void seedConfiguration(String version) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_configuration_window (configuration_version, opened_at) "
                    + "VALUES ('" + version + "', TIMESTAMP '2026-11-29 00:00:00+00')");
        }
    }

    private void seedTaskIdentity(String id, String inputRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_task_identity (task_identity_id, task_input_ref, created_at) "
                    + "VALUES ('" + id + "', '" + inputRef + "', TIMESTAMP '2026-11-29 00:00:00+00')");
        }
    }

    @Test
    void migrationCreatesExpectedTables() throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT table_name FROM information_schema.tables WHERE table_schema = 'PUBLIC'")) {
            while (rs.next()) {
                tables.add(rs.getString(1).toUpperCase());
            }
        }
        assertTrue(tables.contains("POOL_DISPATCH_ATTEMPT"), "pool_dispatch_attempt must exist");
        assertTrue(tables.contains("AB_ARM_OUTCOME"), "ab_arm_outcome must exist");
        assertTrue(tables.contains("MEASUREMENT_TASK_IDENTITY"), "measurement_task_identity must exist");
        assertTrue(tables.contains("MEASUREMENT_CONFIGURATION_WINDOW"),
                "measurement_configuration_window must exist");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfiguration() throws SQLException {
        seedConfiguration("cfg-1");
        seedTaskIdentity("task-1", "input-ref-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_attempt (task_identity_id, attempt_ordinal, worker_id, "
                    + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                    + "('task-1', 1, 'worker-a', 1200, 'COMPLETED', 'cfg-1', TIMESTAMP '2026-11-29 00:01:00+00')");
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT worker_id, duration_millis, outcome, configuration_version "
                                + "FROM pool_dispatch_attempt WHERE task_identity_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString(1));
            assertEquals(1200L, rs.getLong(2));
            assertEquals("COMPLETED", rs.getString(3));
            assertEquals("cfg-1", rs.getString(4));
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws SQLException {
        seedConfiguration("cfg-1");
        seedTaskIdentity("task-2", "input-ref-2");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_attempt (task_identity_id, attempt_ordinal, worker_id, "
                    + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                    + "('task-2', 1, 'worker-a', 500, 'FAILED', 'cfg-1', TIMESTAMP '2026-11-29 00:01:00+00')");
            statement.execute("INSERT INTO pool_dispatch_attempt (task_identity_id, attempt_ordinal, worker_id, "
                    + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                    + "('task-2', 2, 'worker-b', 700, 'COMPLETED', 'cfg-1', TIMESTAMP '2026-11-29 00:02:00+00')");
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM pool_dispatch_attempt WHERE task_identity_id = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws SQLException {
        seedConfiguration("cfg-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, worker_id, "
                    + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                    + "('corr-1', 'CONTROL', 'input-ref-9', 'worker-a', 400, 'COMPLETED', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 00:03:00+00')");
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, worker_id, "
                    + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                    + "('corr-1', 'TREATMENT', 'input-ref-9', 'worker-b', 450, 'COMPLETED', 'cfg-1', "
                    + "TIMESTAMP '2026-11-29 00:03:00+00')");
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(DISTINCT task_input_ref) FROM ab_arm_outcome WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, worker_id, "
                        + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                        + "('corr-1', 'CONTROL', 'input-ref-9', 'worker-c', 100, 'COMPLETED', 'cfg-1', "
                        + "TIMESTAMP '2026-11-29 00:04:00+00')");
            }
        }, "duplicate arm for the same correlation id must be rejected");
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        seedConfiguration("cfg-open");
        seedConfiguration("cfg-closed");
        try (Statement statement = connection.createStatement()) {
            statement.execute("UPDATE measurement_configuration_window SET closed_at = "
                    + "TIMESTAMP '2026-11-29 01:00:00+00' WHERE configuration_version = 'cfg-closed'");
        }
        seedTaskIdentity("task-3", "input-ref-3");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO pool_dispatch_attempt (task_identity_id, attempt_ordinal, worker_id, "
                    + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                    + "('task-3', 1, 'worker-a', 100, 'COMPLETED', 'cfg-open', TIMESTAMP '2026-11-29 00:05:00+00')");
            statement.execute("INSERT INTO pool_dispatch_attempt (task_identity_id, attempt_ordinal, worker_id, "
                    + "duration_millis, outcome, configuration_version, recorded_at) VALUES "
                    + "('task-3', 2, 'worker-b', 100, 'COMPLETED', 'cfg-closed', TIMESTAMP '2026-11-29 00:06:00+00')");
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT d.configuration_version FROM pool_dispatch_attempt d "
                                + "JOIN measurement_configuration_window w "
                                + "ON w.configuration_version = d.configuration_version "
                                + "WHERE w.closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString(1));
            assertTrue(!rs.next(), "only records from a complete configuration window are returned");
        }
    }
}
