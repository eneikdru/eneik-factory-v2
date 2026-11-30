package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Focused verification of the measurement evidence schema.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it. The migration
 * is loaded from the classpath resource path used by Flyway.</p>
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "/db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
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

    private void applyMigration() throws Exception {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String chunk : sql.split(";")) {
                String trimmed = chunk.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private String readMigration() throws Exception {
        try (var stream = getClass().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(stream, "migration resource must exist on the classpath: " + MIGRATION_RESOURCE);
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        try (var insert = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity, attempt_number, correlation_id, worker_id, "
                        + "outcome, duration_ms, config_version, config_window_start, task_input_ref, started_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?, CURRENT_TIMESTAMP)")) {
            insert.setString(1, "task-1");
            insert.setInt(2, 1);
            insert.setString(3, "corr-1");
            insert.setString(4, "worker-7");
            insert.setString(5, "completed");
            insert.setLong(6, 1234L);
            insert.setString(7, "cfg-2026-11-29");
            insert.setString(8, "input-ref-1");
            insert.executeUpdate();
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM dispatch_attempt")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals("cfg-2026-11-29", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        insertAttempt("task-2", 1, "corr-2", "worker-a", "failed");
        insertAttempt("task-2", 2, "corr-2", "worker-b", "completed");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM dispatch_attempt WHERE task_identity = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void duplicateAttemptNumberForSameTaskIsRejected() throws Exception {
        insertAttempt("task-3", 1, "corr-3", "worker-a", "failed");
        assertThrows(SQLException.class,
                () -> insertAttempt("task-3", 1, "corr-3", "worker-b", "completed"));
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        insertArm("corr-ab-1", "control", "input-ref-ab", "completed");
        insertArm("corr-ab-1", "treatment", "input-ref-ab", "completed");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS arms, COUNT(DISTINCT task_input_ref) AS inputs "
                             + "FROM ab_run_arm WHERE correlation_id = 'corr-ab-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("arms"));
            assertEquals(1, rs.getInt("inputs"));
        }
    }

    @Test
    void calibrationQueryCanRestrictToCompleteConfigurationWindows() throws Exception {
        insertAttemptWithWindow("task-4", 1, "corr-4", "worker-a", "completed", "cfg-a", false);
        insertAttemptWithWindow("task-5", 1, "corr-5", "worker-b", "completed", "cfg-b", true);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS complete_windows FROM dispatch_attempt "
                             + "WHERE config_window_end IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("complete_windows"));
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() {
        assertThrows(SQLException.class,
                () -> insertAttempt("task-6", 1, "corr-6", "worker-a", "maybe"));
    }

    private void insertAttempt(String taskIdentity, int attemptNumber, String correlationId,
                               String workerId, String outcome) throws SQLException {
        try (var insert = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity, attempt_number, correlation_id, worker_id, "
                        + "outcome, duration_ms, config_version, config_window_start, task_input_ref, started_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?, CURRENT_TIMESTAMP)")) {
            insert.setString(1, taskIdentity);
            insert.setInt(2, attemptNumber);
            insert.setString(3, correlationId);
            insert.setString(4, workerId);
            insert.setString(5, outcome);
            insert.setLong(6, 10L);
            insert.setString(7, "cfg-1");
            insert.setString(8, "input-ref");
            insert.executeUpdate();
        }
    }

    private void insertAttemptWithWindow(String taskIdentity, int attemptNumber, String correlationId,
                                         String workerId, String outcome, String configVersion,
                                         boolean closedWindow) throws SQLException {
        String sql = closedWindow
                ? "INSERT INTO dispatch_attempt (task_identity, attempt_number, correlation_id, worker_id, "
                        + "outcome, duration_ms, config_version, config_window_start, config_window_end, "
                        + "task_input_ref, started_at) VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, "
                        + "CURRENT_TIMESTAMP, ?, CURRENT_TIMESTAMP)"
                : "INSERT INTO dispatch_attempt (task_identity, attempt_number, correlation_id, worker_id, "
                        + "outcome, duration_ms, config_version, config_window_start, task_input_ref, started_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?, CURRENT_TIMESTAMP)";
        try (var insert = connection.prepareStatement(sql)) {
            insert.setString(1, taskIdentity);
            insert.setInt(2, attemptNumber);
            insert.setString(3, correlationId);
            insert.setString(4, workerId);
            insert.setString(5, outcome);
            insert.setLong(6, 10L);
            insert.setString(7, configVersion);
            insert.setString(8, "input-ref");
            insert.executeUpdate();
        }
    }

    private void insertArm(String correlationId, String arm, String taskInputRef, String outcome)
            throws SQLException {
        try (var insert = connection.prepareStatement(
                "INSERT INTO ab_run_arm (correlation_id, arm, task_input_ref, outcome, duration_ms, "
                        + "config_version, config_window_start, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")) {
            insert.setString(1, correlationId);
            insert.setString(2, arm);
            insert.setString(3, taskInputRef);
            insert.setString(4, outcome);
            insert.setLong(5, 10L);
            insert.setString(6, "cfg-1");
            insert.executeUpdate();
        }
    }
}
