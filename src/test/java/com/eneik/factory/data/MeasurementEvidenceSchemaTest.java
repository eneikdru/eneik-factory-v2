package com.eneik.factory.data;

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
 * Focused schema verification for the measurement evidence tables.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class MeasurementEvidenceSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/"
                    + "V20261129223435304__create_measurement_evidence_schema.sql'");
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
        UUID taskIdentity = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        insertConfiguration("cfg-1", true);
        insertTaskIdentity(taskIdentity, "input-ref-1");
        insertDispatchAttempt(attempt, taskIdentity, 1, "worker-a", 1200L, "COMPLETED", "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, configuration_version "
                             + "FROM measurement_dispatch_attempt WHERE attempt_id = '" + attempt + "'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void abRunStoresBothArmsUnderOneCorrelationIdWithIdenticalInputReference() throws SQLException {
        UUID correlation = UUID.randomUUID();
        insertConfiguration("cfg-1", true);
        insertAbRun(UUID.randomUUID(), correlation, "CONTROL", "input-ref-9", "cfg-1");
        insertAbRun(UUID.randomUUID(), correlation, "TREATMENT", "input-ref-9", "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                             + "FROM measurement_ab_run WHERE correlation_id = '" + correlation + "'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("arms"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws SQLException {
        UUID taskIdentity = UUID.randomUUID();
        insertConfiguration("cfg-1", true);
        insertTaskIdentity(taskIdentity, "input-ref-2");
        insertDispatchAttempt(UUID.randomUUID(), taskIdentity, 1, "worker-a", 500L, "FAILED", "cfg-1");
        insertDispatchAttempt(UUID.randomUUID(), taskIdentity, 2, "worker-b", 700L, "COMPLETED", "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM measurement_dispatch_attempt "
                             + "WHERE task_identity_id = '" + taskIdentity + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void calibrationViewReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        UUID completeTask = UUID.randomUUID();
        UUID openTask = UUID.randomUUID();
        insertConfiguration("cfg-complete", true);
        insertConfiguration("cfg-open", false);
        insertTaskIdentity(completeTask, "input-ref-3");
        insertTaskIdentity(openTask, "input-ref-4");
        insertDispatchAttempt(UUID.randomUUID(), completeTask, 1, "worker-a", 100L, "COMPLETED", "cfg-complete");
        insertDispatchAttempt(UUID.randomUUID(), openTask, 1, "worker-b", 200L, "COMPLETED", "cfg-open");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT configuration_version FROM measurement_calibration_evidence")) {
            assertTrue(rs.next());
            assertEquals("cfg-complete", rs.getString("configuration_version"));
            assertTrue(!rs.next(), "open configuration window must not appear in calibration evidence");
        }
    }

    @Test
    void unknownOutcomeIsRejectedByCheckConstraint() {
        UUID taskIdentity = UUID.randomUUID();
        assertThrows(SQLException.class, () -> {
            insertConfiguration("cfg-1", true);
            insertTaskIdentity(taskIdentity, "input-ref-5");
            insertDispatchAttempt(UUID.randomUUID(), taskIdentity, 1, "worker-a", 10L, "MAYBE", "cfg-1");
        });
    }

    private void insertConfiguration(String version, boolean complete) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_configuration "
                    + "(configuration_version, window_started_at, window_closed_at, is_complete) VALUES ('"
                    + version + "', TIMESTAMP '2026-11-29 00:00:00+00', "
                    + (complete ? "TIMESTAMP '2026-11-29 12:00:00+00'" : "NULL") + ", "
                    + complete + ")");
        }
    }

    private void insertTaskIdentity(UUID id, String inputRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_task_identity (task_identity_id, task_input_ref) "
                    + "VALUES ('" + id + "', '" + inputRef + "')");
        }
    }

    private void insertDispatchAttempt(UUID attemptId, UUID taskIdentity, int ordinal, String workerId,
                                       long durationMillis, String outcome, String configurationVersion)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_dispatch_attempt "
                    + "(attempt_id, task_identity_id, attempt_ordinal, worker_id, duration_millis, outcome, "
                    + "configuration_version, dispatched_at) VALUES ('" + attemptId + "', '" + taskIdentity
                    + "', " + ordinal + ", '" + workerId + "', " + durationMillis + ", '" + outcome + "', '"
                    + configurationVersion + "', TIMESTAMP '2026-11-29 01:00:00+00')");
        }
    }

    private void insertAbRun(UUID abRunId, UUID correlationId, String arm, String inputRef,
                             String configurationVersion) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_ab_run "
                    + "(ab_run_id, correlation_id, arm, task_input_ref, configuration_version, started_at) "
                    + "VALUES ('" + abRunId + "', '" + correlationId + "', '" + arm + "', '" + inputRef
                    + "', '" + configurationVersion + "', TIMESTAMP '2026-11-29 01:00:00+00')");
        }
    }
}
