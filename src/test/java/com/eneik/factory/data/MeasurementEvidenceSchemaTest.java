package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the measurement-evidence schema: dispatch attempts store worker id,
 * duration, outcome and configuration version; A/B outcomes share a correlation
 * id with an identical task input reference; requeued attempts link to one task
 * identity; and calibration queries can restrict to a configuration window.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute(readMigration());
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private static String readMigration() throws IOException {
        try (InputStream in = MeasurementEvidenceSchemaTest.class
                .getClassLoader().getResourceAsStream(MIGRATION)) {
            if (in == null) {
                throw new IOException("Migration not found on classpath: " + MIGRATION);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_key, attempt_no, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('task-1', 1, 'worker-7', 1234, 'COMPLETED', 'cfg-2026-11-29')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT worker_id, duration_ms, outcome, "
                     + "configuration_version FROM evidence_dispatch_attempt WHERE task_key = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-2026-11-29", rs.getString("configuration_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_key, attempt_no, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('task-9', 1, 'worker-1', 500, 'FAILED', 'cfg-a')");
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_key, attempt_no, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('task-9', 2, 'worker-2', 700, 'COMPLETED', 'cfg-a')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM evidence_dispatch_attempt WHERE task_key = 'task-9'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abOutcomesShareCorrelationIdAndTaskInputReference() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_ab_outcome "
                    + "(correlation_id, arm, task_input_ref, task_key, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('corr-1', 'A', 'input-hash-abc', 'task-3', 'worker-a', 100, 'COMPLETED', 'cfg-a')");
            statement.execute("INSERT INTO evidence_ab_outcome "
                    + "(correlation_id, arm, task_input_ref, task_key, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('corr-1', 'B', 'input-hash-abc', 'task-3', 'worker-b', 120, 'COMPLETED', 'cfg-a')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(DISTINCT task_input_ref) "
                     + "FROM evidence_ab_outcome WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void calibrationQueryRestrictsToConfigurationWindow() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_key, attempt_no, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('task-1', 1, 'worker-1', 100, 'COMPLETED', 'cfg-old')");
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_key, attempt_no, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('task-2', 1, 'worker-1', 200, 'COMPLETED', 'cfg-new')");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM evidence_dispatch_attempt "
                     + "WHERE configuration_version = 'cfg-new'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO evidence_dispatch_attempt "
                    + "(task_key, attempt_no, worker_id, duration_ms, outcome, configuration_version) "
                    + "VALUES ('task-5', 1, 'worker-1', 100, 'COMPLETED', 'cfg-a')");
        }
        SQLException failure = assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO evidence_dispatch_attempt "
                        + "(task_key, attempt_no, worker_id, duration_ms, outcome, configuration_version) "
                        + "VALUES ('task-5', 1, 'worker-2', 200, 'FAILED', 'cfg-a')");
            }
        });
        assertFalse(failure.getMessage() == null || failure.getMessage().isEmpty());
    }
}
