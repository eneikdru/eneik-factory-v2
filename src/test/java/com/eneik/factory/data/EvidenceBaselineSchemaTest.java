package com.eneik.factory.data;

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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the measurement-evidence baseline.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the reserved Flyway migration script directly, so the test asserts the
 * storage contract without depending on a live PostgreSQL instance.</p>
 */
class EvidenceBaselineSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws IOException, SQLException {
        String script = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String raw : script.split(";")) {
                String sql = stripComments(raw).trim();
                if (sql.isEmpty()) {
                    continue;
                }
                statement.execute(sql);
            }
        }
    }

    private static String readMigration() throws IOException {
        try (InputStream in = EvidenceBaselineSchemaTest.class
                .getClassLoader()
                .getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String stripComments(String sql) {
        StringBuilder out = new StringBuilder();
        for (String line : sql.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--")) {
                continue;
            }
            out.append(line).append('\n');
        }
        return out.toString();
    }

    private void seedWindow(String configVersion) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_configuration_window "
                    + "(config_version, window_started_at, window_closed_at) VALUES ('"
                    + configVersion + "', TIMESTAMP '2026-11-01 00:00:00', "
                    + "TIMESTAMP '2026-11-30 00:00:00')");
        }
    }

    private void seedTask(String taskIdentity, String inputRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_task_identity "
                    + "(task_identity, task_input_ref) VALUES ('"
                    + taskIdentity + "', '" + inputRef + "')");
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        seedWindow("cfg-1");
        seedTask("task-1", "input-1");

        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_identity, worker_id, attempt_ordinal, outcome, duration_millis, "
                    + "config_version, started_at, finished_at) VALUES "
                    + "('task-1', 'worker-7', 1, 'COMPLETED', 1234, 'cfg-1', "
                    + "TIMESTAMP '2026-11-10 10:00:00', TIMESTAMP '2026-11-10 10:00:01')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT worker_id, duration_millis, outcome, "
                     + "config_version FROM evidence_dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        seedWindow("cfg-1");
        seedTask("task-2", "input-2");

        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_identity, worker_id, attempt_ordinal, outcome, duration_millis, "
                    + "config_version, started_at, finished_at) VALUES "
                    + "('task-2', 'worker-a', 1, 'FAILED', 500, 'cfg-1', "
                    + "TIMESTAMP '2026-11-10 10:00:00', TIMESTAMP '2026-11-10 10:00:01')");
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_identity, worker_id, attempt_ordinal, outcome, duration_millis, "
                    + "config_version, started_at, finished_at) VALUES "
                    + "('task-2', 'worker-b', 2, 'COMPLETED', 700, 'cfg-1', "
                    + "TIMESTAMP '2026-11-10 10:05:00', TIMESTAMP '2026-11-10 10:05:01')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) AS n FROM evidence_dispatch_attempt "
                     + "WHERE task_identity = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("n"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws Exception {
        seedWindow("cfg-1");
        seedTask("task-3", "input-3");

        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_ab_arm_outcome "
                    + "(correlation_id, arm, task_identity, task_input_ref, worker_id, outcome, "
                    + "duration_millis, config_version) VALUES "
                    + "('corr-1', 'CONTROL', 'task-3', 'input-3', 'worker-a', 'COMPLETED', 100, 'cfg-1')");
            statement.execute("INSERT INTO evidence_ab_arm_outcome "
                    + "(correlation_id, arm, task_identity, task_input_ref, worker_id, outcome, "
                    + "duration_millis, config_version) VALUES "
                    + "('corr-1', 'TREATMENT', 'task-3', 'input-3', 'worker-b', 'COMPLETED', 90, 'cfg-1')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(DISTINCT task_input_ref) AS n "
                     + "FROM evidence_ab_arm_outcome WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("n"));
        }
    }

    @Test
    void abArmsWithDivergentInputReferenceAreRejected() throws Exception {
        seedWindow("cfg-1");
        seedTask("task-4", "input-4");

        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_ab_arm_outcome "
                    + "(correlation_id, arm, task_identity, task_input_ref, worker_id, outcome, "
                    + "duration_millis, config_version) VALUES "
                    + "('corr-2', 'CONTROL', 'task-4', 'input-4', 'worker-a', 'COMPLETED', 100, 'cfg-1')");
        }

        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO evidence_ab_arm_outcome "
                        + "(correlation_id, arm, task_identity, task_input_ref, worker_id, outcome, "
                        + "duration_millis, config_version) VALUES "
                        + "('corr-2', 'TREATMENT', 'task-4', 'input-4-mutated', 'worker-b', "
                        + "'COMPLETED', 90, 'cfg-1')");
            }
        });
    }

    @Test
    void calibrationQueryReturnsOnlyClosedConfigurationWindows() throws Exception {
        seedWindow("cfg-closed");
        seedTask("task-5", "input-5");

        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_configuration_window "
                    + "(config_version, window_started_at, window_closed_at) VALUES "
                    + "('cfg-open', TIMESTAMP '2026-12-01 00:00:00', NULL)");
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_identity, worker_id, attempt_ordinal, outcome, duration_millis, "
                    + "config_version, started_at, finished_at) VALUES "
                    + "('task-5', 'worker-a', 1, 'COMPLETED', 100, 'cfg-closed', "
                    + "TIMESTAMP '2026-11-10 10:00:00', TIMESTAMP '2026-11-10 10:00:01')");
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_identity, worker_id, attempt_ordinal, outcome, duration_millis, "
                    + "config_version, started_at, finished_at) VALUES "
                    + "('task-5', 'worker-b', 2, 'COMPLETED', 110, 'cfg-open', "
                    + "TIMESTAMP '2026-12-05 10:00:00', TIMESTAMP '2026-12-05 10:00:01')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT d.config_version FROM evidence_dispatch_attempt d "
                     + "JOIN evidence_configuration_window w ON w.config_version = d.config_version "
                     + "WHERE w.window_closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString("config_version"));
            assertTrue(!rs.next(), "only closed configuration windows may feed calibration");
        }
    }
}
