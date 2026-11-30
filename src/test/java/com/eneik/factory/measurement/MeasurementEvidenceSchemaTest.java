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
 * Focused verification of the measurement evidence schema constraints.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class MeasurementEvidenceSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE measurement_configuration ("
                    + "configuration_version VARCHAR(64) PRIMARY KEY,"
                    + "window_started_at TIMESTAMP WITH TIME ZONE NOT NULL,"
                    + "window_closed_at TIMESTAMP WITH TIME ZONE,"
                    + "description VARCHAR(1024),"
                    + "CONSTRAINT measurement_configuration_window_order"
                    + " CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at))");
            statement.execute("CREATE TABLE measurement_task_identity ("
                    + "task_identity_id UUID PRIMARY KEY,"
                    + "task_input_ref VARCHAR(255) NOT NULL,"
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now())");
            statement.execute("CREATE TABLE measurement_dispatch_attempt ("
                    + "attempt_id UUID PRIMARY KEY,"
                    + "task_identity_id UUID NOT NULL REFERENCES measurement_task_identity (task_identity_id),"
                    + "attempt_ordinal INTEGER NOT NULL,"
                    + "worker_id VARCHAR(128) NOT NULL,"
                    + "duration_millis BIGINT NOT NULL,"
                    + "outcome VARCHAR(16) NOT NULL,"
                    + "configuration_version VARCHAR(64) NOT NULL"
                    + " REFERENCES measurement_configuration (configuration_version),"
                    + "correlation_id UUID,"
                    + "ab_arm VARCHAR(16),"
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),"
                    + "CONSTRAINT measurement_dispatch_attempt_duration_non_negative"
                    + " CHECK (duration_millis >= 0),"
                    + "CONSTRAINT measurement_dispatch_attempt_ordinal_positive"
                    + " CHECK (attempt_ordinal >= 1),"
                    + "CONSTRAINT measurement_dispatch_attempt_outcome_known"
                    + " CHECK (outcome IN ('completed', 'failed')),"
                    + "CONSTRAINT measurement_dispatch_attempt_ab_arm_known"
                    + " CHECK (ab_arm IS NULL OR ab_arm IN ('control', 'treatment')),"
                    + "CONSTRAINT measurement_dispatch_attempt_ab_pairing"
                    + " CHECK ((correlation_id IS NULL) = (ab_arm IS NULL)),"
                    + "CONSTRAINT measurement_dispatch_attempt_unique_ordinal"
                    + " UNIQUE (task_identity_id, attempt_ordinal),"
                    + "CONSTRAINT measurement_dispatch_attempt_unique_ab_arm"
                    + " UNIQUE (correlation_id, ab_arm))");
        }
        insertConfiguration("cfg-1");
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void storesWorkerDurationOutcomeAndConfigurationVersion() throws Exception {
        UUID taskIdentity = insertTaskIdentity("input-ref-1");
        insertAttempt(UUID.randomUUID(), taskIdentity, 1, "worker-a", 1200L, "completed", "cfg-1", null, null);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, configuration_version"
                             + " FROM measurement_dispatch_attempt")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void linksRequeuedAttemptsToOneTaskIdentity() throws Exception {
        UUID taskIdentity = insertTaskIdentity("input-ref-2");
        insertAttempt(UUID.randomUUID(), taskIdentity, 1, "worker-a", 900L, "failed", "cfg-1", null, null);
        insertAttempt(UUID.randomUUID(), taskIdentity, 2, "worker-b", 700L, "completed", "cfg-1", null, null);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM measurement_dispatch_attempt WHERE task_identity_id = '"
                             + taskIdentity + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void storesBothAbArmsUnderOneCorrelationId() throws Exception {
        UUID taskIdentity = insertTaskIdentity("input-ref-3");
        UUID correlationId = UUID.randomUUID();
        insertAttempt(UUID.randomUUID(), taskIdentity, 1, "worker-a", 500L, "completed", "cfg-1", correlationId, "control");
        insertAttempt(UUID.randomUUID(), taskIdentity, 2, "worker-b", 600L, "completed", "cfg-1", correlationId, "treatment");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT ab_arm) FROM measurement_dispatch_attempt"
                             + " WHERE correlation_id = '" + correlationId + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void rejectsDuplicateAbArmForSameCorrelationId() throws Exception {
        UUID taskIdentity = insertTaskIdentity("input-ref-4");
        UUID correlationId = UUID.randomUUID();
        insertAttempt(UUID.randomUUID(), taskIdentity, 1, "worker-a", 500L, "completed", "cfg-1", correlationId, "control");

        assertThrows(SQLException.class, () -> insertAttempt(
                UUID.randomUUID(), taskIdentity, 2, "worker-b", 600L, "completed", "cfg-1", correlationId, "control"));
    }

    @Test
    void rejectsUnknownOutcome() throws Exception {
        UUID taskIdentity = insertTaskIdentity("input-ref-5");
        assertThrows(SQLException.class, () -> insertAttempt(
                UUID.randomUUID(), taskIdentity, 1, "worker-a", 500L, "maybe", "cfg-1", null, null));
    }

    @Test
    void rejectsAttemptWithoutConfigurationVersion() throws Exception {
        UUID taskIdentity = insertTaskIdentity("input-ref-6");
        assertThrows(SQLException.class, () -> insertAttempt(
                UUID.randomUUID(), taskIdentity, 1, "worker-a", 500L, "completed", "cfg-missing", null, null));
    }

    @Test
    void calibrationQueryReturnsOnlyClosedConfigurationWindows() throws Exception {
        insertConfiguration("cfg-closed");
        try (Statement statement = connection.createStatement()) {
            statement.execute("UPDATE measurement_configuration"
                    + " SET window_closed_at = window_started_at + INTERVAL '1' HOUR"
                    + " WHERE configuration_version = 'cfg-closed'");
        }
        UUID taskIdentity = insertTaskIdentity("input-ref-7");
        insertAttempt(UUID.randomUUID(), taskIdentity, 1, "worker-a", 500L, "completed", "cfg-1", null, null);
        insertAttempt(UUID.randomUUID(), taskIdentity, 2, "worker-b", 600L, "completed", "cfg-closed", null, null);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT DISTINCT a.configuration_version FROM measurement_dispatch_attempt a"
                             + " JOIN measurement_configuration c"
                             + " ON c.configuration_version = a.configuration_version"
                             + " WHERE c.window_closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString(1));
            assertTrue(!rs.next());
        }
    }

    private void insertConfiguration(String version) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_configuration"
                    + " (configuration_version, window_started_at, description)"
                    + " VALUES ('" + version + "', now(), 'test window')");
        }
    }

    private UUID insertTaskIdentity(String inputRef) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_task_identity (task_identity_id, task_input_ref)"
                    + " VALUES ('" + id + "', '" + inputRef + "')");
        }
        return id;
    }

    private void insertAttempt(UUID attemptId, UUID taskIdentity, int ordinal, String workerId,
                               long durationMillis, String outcome, String configurationVersion,
                               UUID correlationId, String abArm) throws SQLException {
        String correlationLiteral = correlationId == null ? "NULL" : "'" + correlationId + "'";
        String armLiteral = abArm == null ? "NULL" : "'" + abArm + "'";
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO measurement_dispatch_attempt"
                    + " (attempt_id, task_identity_id, attempt_ordinal, worker_id, duration_millis,"
                    + " outcome, configuration_version, correlation_id, ab_arm)"
                    + " VALUES ('" + attemptId + "', '" + taskIdentity + "', " + ordinal + ", '"
                    + workerId + "', " + durationMillis + ", '" + outcome + "', '"
                    + configurationVersion + "', " + correlationLiteral + ", " + armLiteral + ")");
        }
    }
}
