package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement evidence migration.
 *
 * <p>Runs the reserved migration against an in-memory H2 database and asserts the
 * acceptance criteria: dispatch attempts store worker id, duration, outcome and the
 * configuration version in force; A/B arms share one correlation id and one task input
 * reference; requeued attempts link to a single task identity; calibration queries can
 * restrict to a complete configuration window.
 */
class MeasurementEvidenceSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_schema.sql");

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1", "sa", "");
        String ddl = Files.readString(MIGRATION, StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String sql : splitStatements(ddl)) {
                statement.execute(sql);
            }
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        insertTaskIdentity("T-1", "input-ref-1");
        insertConfigVersion("cfg-1", "2026-01-01 00:00:00+00", null);
        insertAttempt("A-1", "T-1", "worker-7", "cfg-1", 1, "COMPLETED", 1500L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, config_version "
                             + "FROM measurement_dispatch_attempt WHERE attempt_id = 'A-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1500L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        insertTaskIdentity("T-2", "input-ref-2");
        insertConfigVersion("cfg-2", "2026-01-01 00:00:00+00", null);
        insertAttempt("A-2a", "T-2", "worker-a", "cfg-2", 1, "COMPLETED", 900L);
        insertAttempt("A-2b", "T-2", "worker-b", "cfg-2", 2, "COMPLETED", 1100L);
        insertAbArm("AB-1", "corr-9", "T-2", "A", "A-2a", "cfg-2", "COMPLETED");
        insertAbArm("AB-2", "corr-9", "T-2", "B", "A-2b", "cfg-2", "COMPLETED");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT o.task_identity_id) AS identities, COUNT(*) AS arms "
                             + "FROM measurement_ab_arm_outcome o WHERE o.correlation_id = 'corr-9'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("arms"));
            assertEquals(1, rs.getInt("identities"));
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws SQLException {
        insertTaskIdentity("T-3", "input-ref-3");
        insertConfigVersion("cfg-3", "2026-01-01 00:00:00+00", null);
        insertAttempt("A-3a", "T-3", "worker-x", "cfg-3", 1, "FAILED", 400L);
        insertAttempt("A-3b", "T-3", "worker-y", "cfg-3", 2, "COMPLETED", 1200L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM measurement_dispatch_attempt "
                             + "WHERE task_identity_id = 'T-3'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        insertTaskIdentity("T-4", "input-ref-4");
        insertConfigVersion("cfg-open", "2026-01-01 00:00:00+00", null);
        insertConfigVersion("cfg-closed", "2026-01-01 00:00:00+00", "2026-01-02 00:00:00+00");
        insertAttempt("A-4a", "T-4", "worker-p", "cfg-open", 1, "COMPLETED", 500L);
        insertAttempt("A-4b", "T-4", "worker-q", "cfg-closed", 2, "COMPLETED", 700L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT d.attempt_id FROM measurement_dispatch_attempt d "
                             + "JOIN measurement_configuration_version c "
                             + "ON c.config_version = d.config_version "
                             + "WHERE c.window_closed_at IS NOT NULL ORDER BY d.attempt_id")) {
            assertTrue(rs.next());
            assertEquals("A-4b", rs.getString("attempt_id"));
            assertTrue(!rs.next());
        }
    }

    @Test
    void duplicateArmWithinCorrelationIsRejected() throws SQLException {
        insertTaskIdentity("T-5", "input-ref-5");
        insertConfigVersion("cfg-5", "2026-01-01 00:00:00+00", null);
        insertAttempt("A-5a", "T-5", "worker-m", "cfg-5", 1, "COMPLETED", 300L);
        insertAttempt("A-5b", "T-5", "worker-n", "cfg-5", 2, "COMPLETED", 350L);
        insertAbArm("AB-5a", "corr-5", "T-5", "A", "A-5a", "cfg-5", "COMPLETED");

        assertThrows(SQLException.class,
                () -> insertAbArm("AB-5b", "corr-5", "T-5", "A", "A-5b", "cfg-5", "COMPLETED"));
    }

    private void insertTaskIdentity(String id, String inputRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_task_identity (task_identity_id, task_input_ref) VALUES ('"
                    + id + "', '" + inputRef + "')");
        }
    }

    private void insertConfigVersion(String version, String startedAt, String closedAt) throws SQLException {
        String closed = closedAt == null ? "NULL" : "TIMESTAMP WITH TIME ZONE '" + closedAt + "'";
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_configuration_version "
                    + "(config_version, window_started_at, window_closed_at) VALUES ('"
                    + version + "', TIMESTAMP WITH TIME ZONE '" + startedAt + "', " + closed + ")");
        }
    }

    private void insertAttempt(String attemptId, String taskIdentityId, String workerId, String configVersion,
                               int ordinal, String outcome, long durationMillis) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_dispatch_attempt "
                    + "(attempt_id, task_identity_id, worker_id, config_version, attempt_ordinal, "
                    + "started_at, finished_at, duration_millis, outcome) VALUES ('"
                    + attemptId + "', '" + taskIdentityId + "', '" + workerId + "', '" + configVersion + "', "
                    + ordinal + ", TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00', "
                    + "TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:01+00', " + durationMillis + ", '" + outcome + "')");
        }
    }

    private void insertAbArm(String armOutcomeId, String correlationId, String taskIdentityId, String arm,
                             String attemptId, String configVersion, String outcome) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_ab_arm_outcome "
                    + "(arm_outcome_id, correlation_id, task_identity_id, arm, attempt_id, config_version, outcome) "
                    + "VALUES ('" + armOutcomeId + "', '" + correlationId + "', '" + taskIdentityId + "', '"
                    + arm + "', '" + attemptId + "', '" + configVersion + "', '" + outcome + "')");
        }
    }

    private static List<String> splitStatements(String ddl) {
        StringBuilder cleaned = new StringBuilder();
        for (String line : ddl.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                continue;
            }
            cleaned.append(line).append('\n');
        }
        return List.of(cleaned.toString().split(";"));
    }
}
