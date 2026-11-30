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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence baseline schema.
 *
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL mode so
 * the acceptance criteria for this slice are checked without a live cluster:
 * dispatch records carry worker id, duration, outcome and configuration
 * version; a Shadow A/B pair shares one correlation id and one task input
 * reference; requeued attempts collapse onto a single task identity; and
 * calibration queries can restrict to a complete configuration window.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            for (String sql : loadStatements()) {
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
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        execute("INSERT INTO pool_dispatch_attempt "
                + "(task_identity, attempt_number, worker_id, duration_millis, outcome, config_version, task_input_ref) "
                + "VALUES ('task-1', 1, 'worker-7', 1234, 'COMPLETED', 'cfg-2026-11-29', 'input-ref-1')");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, config_version "
                             + "FROM pool_dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next(), "dispatch record must be stored");
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-2026-11-29", rs.getString("config_version"));
        }
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        execute("INSERT INTO ab_arm_outcome "
                + "(correlation_id, arm, task_identity, task_input_ref, worker_id, duration_millis, outcome, config_version) "
                + "VALUES ('corr-9', 'A', 'task-9', 'input-ref-9', 'worker-a', 100, 'COMPLETED', 'cfg-1')");
        execute("INSERT INTO ab_arm_outcome "
                + "(correlation_id, arm, task_identity, task_input_ref, worker_id, duration_millis, outcome, config_version) "
                + "VALUES ('corr-9', 'B', 'task-9', 'input-ref-9', 'worker-b', 120, 'FAILED', 'cfg-1')");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS arms, COUNT(DISTINCT task_input_ref) AS refs "
                             + "FROM ab_arm_outcome WHERE correlation_id = 'corr-9'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("arms"));
            assertEquals(1, rs.getInt("refs"), "both arms must reference the identical task input");
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws SQLException {
        execute("INSERT INTO ab_arm_outcome "
                + "(correlation_id, arm, task_identity, task_input_ref, worker_id, duration_millis, outcome, config_version) "
                + "VALUES ('corr-dup', 'A', 'task-dup', 'input-ref-dup', 'worker-a', 10, 'COMPLETED', 'cfg-1')");

        assertThrows(SQLException.class, () -> execute("INSERT INTO ab_arm_outcome "
                + "(correlation_id, arm, task_identity, task_input_ref, worker_id, duration_millis, outcome, config_version) "
                + "VALUES ('corr-dup', 'A', 'task-dup', 'input-ref-dup', 'worker-c', 11, 'COMPLETED', 'cfg-1')"));
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws SQLException {
        execute("INSERT INTO pool_dispatch_attempt "
                + "(task_identity, attempt_number, worker_id, duration_millis, outcome, config_version, task_input_ref) "
                + "VALUES ('task-requeue', 1, 'worker-1', 500, 'FAILED', 'cfg-1', 'input-ref-r')");
        execute("INSERT INTO pool_dispatch_attempt "
                + "(task_identity, attempt_number, worker_id, duration_millis, outcome, config_version, task_input_ref) "
                + "VALUES ('task-requeue', 2, 'worker-2', 700, 'COMPLETED', 'cfg-1', 'input-ref-r')");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts, COUNT(DISTINCT worker_id) AS workers "
                             + "FROM pool_dispatch_attempt WHERE task_identity = 'task-requeue'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
            assertEquals(2, rs.getInt("workers"));
        }
    }

    @Test
    void calibrationQueryRestrictsToCompleteConfigurationWindow() throws SQLException {
        execute("INSERT INTO pool_dispatch_attempt "
                + "(task_identity, attempt_number, worker_id, duration_millis, outcome, config_version, task_input_ref) "
                + "VALUES ('task-w1', 1, 'worker-1', 100, 'COMPLETED', 'cfg-window', 'input-ref-w1')");
        execute("INSERT INTO pool_dispatch_attempt "
                + "(task_identity, attempt_number, worker_id, duration_millis, outcome, config_version, task_input_ref) "
                + "VALUES ('task-w2', 1, 'worker-2', 200, 'FAILED', 'cfg-window', 'input-ref-w2')");
        execute("INSERT INTO pool_dispatch_attempt "
                + "(task_identity, attempt_number, worker_id, duration_millis, outcome, config_version, task_input_ref) "
                + "VALUES ('task-w3', 1, 'worker-3', 300, 'COMPLETED', 'cfg-other', 'input-ref-w3')");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS in_window FROM pool_dispatch_attempt WHERE config_version = 'cfg-window'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("in_window"));
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() {
        assertThrows(SQLException.class, () -> execute("INSERT INTO pool_dispatch_attempt "
                + "(task_identity, attempt_number, worker_id, duration_millis, outcome, config_version, task_input_ref) "
                + "VALUES ('task-bad', 1, 'worker-1', 10, 'MAYBE', 'cfg-1', 'input-ref-bad')"));
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static List<String> loadStatements() throws IOException {
        String script = readMigration();
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : script.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                String sql = current.toString().trim();
                statements.add(sql.substring(0, sql.length() - 1));
                current.setLength(0);
            }
        }
        if (current.toString().trim().length() > 0) {
            statements.add(current.toString().trim());
        }
        return statements;
    }

    private static String readMigration() throws IOException {
        try (InputStream stream = MeasurementEvidenceSchemaTest.class
                .getClassLoader().getResourceAsStream(MIGRATION)) {
            if (stream == null) {
                throw new IOException("Migration not found on classpath: " + MIGRATION);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
