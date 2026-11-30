package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the measurement evidence baseline.
 *
 * <p>Runs the Flyway migration script against an in-memory H2 database in
 * PostgreSQL compatibility mode and asserts the acceptance criteria of the
 * evidence slice: dispatch records carry worker id, duration, outcome and the
 * configuration version in force; both A/B arms share one correlation id and
 * the identical task input reference; requeued attempts link to one task
 * identity; and only complete configuration windows are usable for calibration.
 */
class MeasurementEvidenceBaselineSchemaTest {

    private static final String MIGRATION_RESOURCE =
            "/db/migration/V20261129223435304__create_measurement_evidence_baseline.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_evidence_" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        applyMigration(connection);
    }

    private static void applyMigration(Connection connection) throws IOException, SQLException {
        String script;
        try (InputStream in = MeasurementEvidenceBaselineSchemaTest.class
                .getResourceAsStream(MIGRATION_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Migration resource not found: " + MIGRATION_RESOURCE);
            }
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Statement statement = connection.createStatement()) {
            for (String raw : script.split(";")) {
                String sql = stripLineComments(raw).trim();
                if (!sql.isEmpty()) {
                    statement.execute(sql);
                }
            }
        }
    }

    private static String stripLineComments(String sql) {
        StringBuilder builder = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--")) {
                builder.append(line).append('\n');
            }
        }
        return builder.toString();
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void seedConfigurationWindow(String configVersion, boolean complete) throws SQLException {
        String closedAt = complete ? "TIMESTAMP '2026-11-29 10:00:00+00'" : "NULL";
        execute("INSERT INTO measurement_configuration_window "
                + "(config_version, window_started_at, window_closed_at, is_complete) VALUES ("
                + "'" + configVersion + "', TIMESTAMP '2026-11-29 09:00:00+00', "
                + closedAt + ", " + complete + ")");
    }

    private void seedTaskIdentity(String taskIdentity, String taskInputRef) throws SQLException {
        execute("INSERT INTO measurement_task_identity (task_identity, task_input_ref) VALUES ("
                + "'" + taskIdentity + "', '" + taskInputRef + "')");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        seedConfigurationWindow("cfg-1", false);
        seedTaskIdentity("task-1", "input-ref-1");

        execute("INSERT INTO measurement_dispatch_attempt "
                + "(task_identity, attempt_no, worker_id, duration_ms, outcome, config_version, "
                + "correlation_id, started_at, finished_at) VALUES ("
                + "'task-1', 1, 'worker-7', 1234, 'COMPLETED', 'cfg-1', 'corr-1', "
                + "TIMESTAMP '2026-11-29 09:01:00+00', TIMESTAMP '2026-11-29 09:01:01+00')");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT worker_id, duration_ms, outcome, config_version "
                                + "FROM measurement_dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next(), "dispatch attempt must be stored");
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void bothAbArmsShareCorrelationIdAndIdenticalTaskInputReference() throws SQLException {
        seedConfigurationWindow("cfg-1", false);

        execute("INSERT INTO measurement_ab_run "
                + "(correlation_id, task_input_ref, config_version, opened_at) VALUES ("
                + "'corr-ab-1', 'input-ref-ab', 'cfg-1', TIMESTAMP '2026-11-29 09:00:00+00')");

        execute("INSERT INTO measurement_ab_arm_outcome "
                + "(correlation_id, arm, worker_id, duration_ms, outcome, config_version) VALUES ("
                + "('corr-ab-1', 'CONTROL', 'worker-a', 900, 'COMPLETED', 'cfg-1')");
        execute("INSERT INTO measurement_ab_arm_outcome "
                + "(correlation_id, arm, worker_id, duration_ms, outcome, config_version) VALUES ("
                + "('corr-ab-1', 'TREATMENT', 'worker-b', 800, 'COMPLETED', 'cfg-1')");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) AS arms, COUNT(DISTINCT correlation_id) AS corr "
                                + "FROM measurement_ab_arm_outcome")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("arms"), "both arms must be stored");
            assertEquals(1, rs.getInt("corr"), "both arms must share one correlation id");
        }

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT task_input_ref FROM measurement_ab_run "
                                + "WHERE correlation_id = 'corr-ab-1'")) {
            assertTrue(rs.next());
            assertEquals("input-ref-ab", rs.getString("task_input_ref"));
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws SQLException {
        seedConfigurationWindow("cfg-1", false);
        seedTaskIdentity("task-requeue", "input-ref-requeue");

        execute("INSERT INTO measurement_dispatch_attempt "
                + "(task_identity, attempt_no, worker_id, duration_ms, outcome, config_version, "
                + "started_at, finished_at) VALUES ('task-requeue', 1, 'worker-a', 500, "
                + "'FAILED', 'cfg-1', TIMESTAMP '2026-11-29 09:01:00+00', "
                + "TIMESTAMP '2026-11-29 09:01:01+00')");
        execute("INSERT INTO measurement_dispatch_attempt "
                + "(task_identity, attempt_no, worker_id, duration_ms, outcome, config_version, "
                + "started_at, finished_at) VALUES ('task-requeue', 2, 'worker-b', 400, "
                + "'COMPLETED', 'cfg-1', TIMESTAMP '2026-11-29 09:02:00+00', "
                + "TIMESTAMP '2026-11-29 09:02:01+00')");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) AS attempts FROM measurement_dispatch_attempt "
                                + "WHERE task_identity = 'task-requeue'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"), "both attempts must link to one task identity");
        }

        assertThrows(SQLException.class, () -> execute("INSERT INTO measurement_dispatch_attempt "
                + "(task_identity, attempt_no, worker_id, duration_ms, outcome, config_version, "
                + "started_at, finished_at) VALUES ('task-requeue', 2, 'worker-c', 100, "
                + "'COMPLETED', 'cfg-1', TIMESTAMP '2026-11-29 09:03:00+00', "
                + "TIMESTAMP '2026-11-29 09:03:01+00')"),
                "duplicate attempt number for the same task identity must be rejected");
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        seedConfigurationWindow("cfg-complete", true);
        seedConfigurationWindow("cfg-open", false);
        seedTaskIdentity("task-c", "input-ref-c");

        execute("INSERT INTO measurement_dispatch_attempt "
                + "(task_identity, attempt_no, worker_id, duration_ms, outcome, config_version, "
                + "started_at, finished_at) VALUES ('task-c', 1, 'worker-a', 100, "
                + "'COMPLETED', 'cfg-complete', TIMESTAMP '2026-11-29 09:01:00+00', "
                + "TIMESTAMP '2026-11-29 09:01:01+00')");
        execute("INSERT INTO measurement_dispatch_attempt "
                + "(task_identity, attempt_no, worker_id, duration_ms, outcome, config_version, "
                + "started_at, finished_at) VALUES ('task-c', 2, 'worker-b', 200, "
                + "'COMPLETED', 'cfg-open', TIMESTAMP '2026-11-29 09:02:00+00', "
                + "TIMESTAMP '2026-11-29 09:02:01+00')");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT a.config_version FROM measurement_dispatch_attempt a "
                                + "JOIN measurement_configuration_window w "
                                + "ON w.config_version = a.config_version "
                                + "WHERE w.is_complete = TRUE")) {
            assertTrue(rs.next(), "complete window evidence must be returned");
            assertEquals("cfg-complete", rs.getString("config_version"));
            assertTrue(!rs.next(), "open window evidence must be excluded from calibration");
        }
    }

    @Test
    void incompleteWindowCannotCarryAClosedTimestamp() {
        assertThrows(SQLException.class, () -> execute(
                "INSERT INTO measurement_configuration_window "
                        + "(config_version, window_started_at, window_closed_at, is_complete) VALUES ("
                        + "'cfg-bad', TIMESTAMP '2026-11-29 09:00:00+00', "
                        + "TIMESTAMP '2026-11-29 10:00:00+00', FALSE)"),
                "an incomplete window must not have a closed timestamp");
    }
}