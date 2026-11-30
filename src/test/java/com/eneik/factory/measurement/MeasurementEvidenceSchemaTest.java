package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Focused schema verification for the measurement evidence baseline.
 *
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL
 * compatibility mode and asserts the four acceptance behaviours that live in
 * the schema itself: configuration version capture, A/B arm pairing under one
 * correlation id, requeue chaining to a single task identity, and the closed
 * configuration window predicate used by calibration queries.
 */
class MeasurementEvidenceSchemaTest {

    private static final String CONFIG_VERSION = "cfg-2026-11-29";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/"
                    + "V20261129223435304__measurement_evidence_baseline.sql'");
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
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        UUID taskIdentity = insertTaskIdentity("input-ref-1");
        insertConfiguration(CONFIG_VERSION, null);
        UUID attempt = insertAttempt(taskIdentity, 1, null, "worker-a", UUID.randomUUID(),
                null, CONFIG_VERSION, "completed", 1200L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, configuration_version "
                             + "FROM measurement_dispatch_attempt WHERE attempt_id = '" + attempt + "'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals(CONFIG_VERSION, rs.getString("configuration_version"));
        }
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        UUID taskIdentity = insertTaskIdentity("input-ref-ab");
        insertConfiguration(CONFIG_VERSION, null);
        UUID correlationId = UUID.randomUUID();
        insertAttempt(taskIdentity, 1, null, "worker-control", correlationId,
                "control", CONFIG_VERSION, "completed", 900L);
        insertAttempt(taskIdentity, 2, null, "worker-treatment", correlationId,
                "treatment", CONFIG_VERSION, "failed", 1500L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT d.correlation_id) AS correlations, "
                             + "COUNT(DISTINCT t.task_input_ref) AS inputs "
                             + "FROM measurement_dispatch_attempt d "
                             + "JOIN measurement_task_identity t "
                             + "ON t.task_identity_id = d.task_identity_id "
                             + "WHERE d.correlation_id = '" + correlationId + "'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("correlations"));
            assertEquals(1, rs.getInt("inputs"));
        }

        assertThrows(SQLException.class, () -> insertAttempt(taskIdentity, 3, null,
                "worker-control-duplicate", correlationId, "control", CONFIG_VERSION,
                "completed", 800L));
    }

    @Test
    void requeuedAttemptLinksBothAttemptsToOneTaskIdentity() throws SQLException {
        UUID taskIdentity = insertTaskIdentity("input-ref-requeue");
        insertConfiguration(CONFIG_VERSION, null);
        UUID first = insertAttempt(taskIdentity, 1, null, "worker-a", UUID.randomUUID(),
                null, CONFIG_VERSION, "failed", 400L);
        UUID second = insertAttempt(taskIdentity, 2, first, "worker-b", UUID.randomUUID(),
                null, CONFIG_VERSION, "completed", 700L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM measurement_dispatch_attempt "
                             + "WHERE task_identity_id = '" + taskIdentity + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT previous_attempt_id FROM measurement_dispatch_attempt "
                             + "WHERE attempt_id = '" + second + "'")) {
            assertTrue(rs.next());
            assertEquals(first.toString(), rs.getString("previous_attempt_id"));
        }

        assertThrows(SQLException.class, () -> insertAttempt(taskIdentity, 3, null,
                "worker-c", UUID.randomUUID(), null, CONFIG_VERSION, "completed", 100L));
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        insertConfiguration("cfg-closed", "2026-11-29T10:00:00Z");
        insertConfiguration("cfg-open", null);
        UUID taskIdentity = insertTaskIdentity("input-ref-calibration");
        insertAttempt(taskIdentity, 1, null, "worker-a", UUID.randomUUID(), null,
                "cfg-closed", "completed", 500L);
        insertAttempt(taskIdentity, 2, null, "worker-b", UUID.randomUUID(), null,
                "cfg-open", "completed", 600L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT d.configuration_version FROM measurement_dispatch_attempt d "
                             + "JOIN measurement_configuration c "
                             + "ON c.configuration_version = d.configuration_version "
                             + "WHERE c.closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString("configuration_version"));
            assertTrue(!rs.next());
        }
    }

    private UUID insertTaskIdentity(String taskInputRef) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_task_identity "
                    + "(task_identity_id, task_input_ref, created_at) VALUES "
                    + "('" + id + "', '" + taskInputRef + "', TIMESTAMP '2026-11-29 09:00:00')");
        }
        return id;
    }

    private void insertConfiguration(String version, String closedAt) throws SQLException {
        String closedLiteral = closedAt == null ? "NULL" : "TIMESTAMP '" + closedAt.replace('T', ' ').replace("Z", "") + "'";
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_configuration "
                    + "(configuration_version, payload, activated_at, closed_at) VALUES "
                    + "('" + version + "', '{}', TIMESTAMP '2026-11-29 08:00:00', " + closedLiteral + ")");
        }
    }

    private UUID insertAttempt(UUID taskIdentity, int ordinal, UUID previousAttempt,
                               String workerId, UUID correlationId, String abArm,
                               String configurationVersion, String outcome,
                               long durationMillis) throws SQLException {
        UUID id = UUID.randomUUID();
        String previousLiteral = previousAttempt == null ? "NULL" : "'" + previousAttempt + "'";
        String armLiteral = abArm == null ? "NULL" : "'" + abArm + "'";
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_dispatch_attempt "
                    + "(attempt_id, task_identity_id, attempt_ordinal, previous_attempt_id, "
                    + "worker_id, correlation_id, ab_arm, configuration_version, outcome, "
                    + "duration_millis, started_at, finished_at) VALUES ("
                    + "'" + id + "', '" + taskIdentity + "', " + ordinal + ", " + previousLiteral + ", "
                    + "'" + workerId + "', '" + correlationId + "', " + armLiteral + ", "
                    + "'" + configurationVersion + "', '" + outcome + "', " + durationMillis + ", "
                    + "TIMESTAMP '2026-11-29 09:00:00', TIMESTAMP '2026-11-29 09:05:00')");
        }
        return id;
    }
}