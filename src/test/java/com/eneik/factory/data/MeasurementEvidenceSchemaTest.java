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
 * Focused schema verification for the measurement evidence baseline.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the same DDL statements as the Flyway migration so the constraints
 * that scoring and calibration rely on are exercised directly.</p>
 */
class MeasurementEvidenceSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_evidence_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE measurement_configuration_window ("
                    + "configuration_version VARCHAR(64) PRIMARY KEY,"
                    + "opened_at TIMESTAMP NOT NULL,"
                    + "closed_at TIMESTAMP,"
                    + "complete BOOLEAN NOT NULL DEFAULT FALSE,"
                    + "CONSTRAINT measurement_configuration_window_closed_after_open"
                    + " CHECK (closed_at IS NULL OR closed_at >= opened_at),"
                    + "CONSTRAINT measurement_configuration_window_complete_requires_close"
                    + " CHECK (NOT complete OR closed_at IS NOT NULL))");
            statement.execute("CREATE TABLE measurement_task_identity ("
                    + "task_identity_id UUID PRIMARY KEY,"
                    + "external_task_ref VARCHAR(255) NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "CONSTRAINT measurement_task_identity_external_ref_unique UNIQUE (external_task_ref))");
            statement.execute("CREATE TABLE measurement_dispatch_attempt ("
                    + "dispatch_attempt_id UUID PRIMARY KEY,"
                    + "task_identity_id UUID NOT NULL,"
                    + "attempt_ordinal INTEGER NOT NULL,"
                    + "worker_id VARCHAR(128) NOT NULL,"
                    + "duration_millis BIGINT NOT NULL,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "configuration_version VARCHAR(64) NOT NULL,"
                    + "correlation_id UUID NOT NULL,"
                    + "task_input_ref VARCHAR(512) NOT NULL,"
                    + "recorded_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "CONSTRAINT measurement_dispatch_attempt_task_fk"
                    + " FOREIGN KEY (task_identity_id) REFERENCES measurement_task_identity (task_identity_id),"
                    + "CONSTRAINT measurement_dispatch_attempt_config_fk"
                    + " FOREIGN KEY (configuration_version) REFERENCES measurement_configuration_window (configuration_version),"
                    + "CONSTRAINT measurement_dispatch_attempt_duration_non_negative CHECK (duration_millis >= 0),"
                    + "CONSTRAINT measurement_dispatch_attempt_ordinal_positive CHECK (attempt_ordinal >= 1),"
                    + "CONSTRAINT measurement_dispatch_attempt_outcome_known"
                    + " CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),"
                    + "CONSTRAINT measurement_dispatch_attempt_identity_ordinal_unique"
                    + " UNIQUE (task_identity_id, attempt_ordinal))");
            statement.execute("CREATE TABLE measurement_ab_arm_outcome ("
                    + "ab_arm_outcome_id UUID PRIMARY KEY,"
                    + "correlation_id UUID NOT NULL,"
                    + "arm VARCHAR(16) NOT NULL,"
                    + "task_input_ref VARCHAR(512) NOT NULL,"
                    + "dispatch_attempt_id UUID NOT NULL,"
                    + "configuration_version VARCHAR(64) NOT NULL,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "score NUMERIC(12, 6),"
                    + "recorded_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "CONSTRAINT measurement_ab_arm_outcome_attempt_fk"
                    + " FOREIGN KEY (dispatch_attempt_id) REFERENCES measurement_dispatch_attempt (dispatch_attempt_id),"
                    + "CONSTRAINT measurement_ab_arm_outcome_config_fk"
                    + " FOREIGN KEY (configuration_version) REFERENCES measurement_configuration_window (configuration_version),"
                    + "CONSTRAINT measurement_ab_arm_outcome_arm_known CHECK (arm IN ('CONTROL', 'TREATMENT')),"
                    + "CONSTRAINT measurement_ab_arm_outcome_outcome_known"
                    + " CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED', 'CANCELLED')),"
                    + "CONSTRAINT measurement_ab_arm_outcome_correlation_arm_unique"
                    + " UNIQUE (correlation_id, arm))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        UUID taskIdentity = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        insertTaskIdentity(taskIdentity, "task-6c57f82d");
        insertConfigurationWindow("cfg-1", true);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + attempt + "', '" + taskIdentity + "', 1, 'worker-7', 1234,"
                    + " 'COMPLETED', 'cfg-1', '" + correlation + "', 'input-ref-1')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT worker_id, duration_millis, outcome, configuration_version"
                     + " FROM measurement_dispatch_attempt WHERE dispatch_attempt_id = '" + attempt + "'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws SQLException {
        UUID taskIdentity = UUID.randomUUID();
        insertTaskIdentity(taskIdentity, "task-requeue");
        insertConfigurationWindow("cfg-1", true);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + UUID.randomUUID() + "', '" + taskIdentity + "', 1, 'worker-a',"
                    + " 500, 'FAILED', 'cfg-1', '" + UUID.randomUUID() + "', 'input-ref-2')");
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + UUID.randomUUID() + "', '" + taskIdentity + "', 2, 'worker-b',"
                    + " 800, 'COMPLETED', 'cfg-1', '" + UUID.randomUUID() + "', 'input-ref-2')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM measurement_dispatch_attempt"
                     + " WHERE task_identity_id = '" + taskIdentity + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void duplicateAttemptOrdinalForSameTaskIdentityIsRejected() throws SQLException {
        UUID taskIdentity = UUID.randomUUID();
        insertTaskIdentity(taskIdentity, "task-duplicate");
        insertConfigurationWindow("cfg-1", true);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + UUID.randomUUID() + "', '" + taskIdentity + "', 1, 'worker-a',"
                    + " 500, 'FAILED', 'cfg-1', '" + UUID.randomUUID() + "', 'input-ref-3')");
        }

        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                        + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                        + " task_input_ref) VALUES ('" + UUID.randomUUID() + "', '" + taskIdentity + "', 1, 'worker-b',"
                        + " 600, 'COMPLETED', 'cfg-1', '" + UUID.randomUUID() + "', 'input-ref-3')");
            }
        });
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        UUID taskIdentity = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        UUID controlAttempt = UUID.randomUUID();
        UUID treatmentAttempt = UUID.randomUUID();
        insertTaskIdentity(taskIdentity, "task-ab");
        insertConfigurationWindow("cfg-1", true);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + controlAttempt + "', '" + taskIdentity + "', 1, 'worker-c',"
                    + " 400, 'COMPLETED', 'cfg-1', '" + correlation + "', 'input-ref-ab')");
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + treatmentAttempt + "', '" + taskIdentity + "', 2, 'worker-d',"
                    + " 350, 'COMPLETED', 'cfg-1', '" + correlation + "', 'input-ref-ab')");
            statement.executeUpdate("INSERT INTO measurement_ab_arm_outcome (ab_arm_outcome_id, correlation_id, arm,"
                    + " task_input_ref, dispatch_attempt_id, configuration_version, outcome, score) VALUES ('"
                    + UUID.randomUUID() + "', '" + correlation + "', 'CONTROL', 'input-ref-ab', '" + controlAttempt
                    + "', 'cfg-1', 'COMPLETED', 0.750000)");
            statement.executeUpdate("INSERT INTO measurement_ab_arm_outcome (ab_arm_outcome_id, correlation_id, arm,"
                    + " task_input_ref, dispatch_attempt_id, configuration_version, outcome, score) VALUES ('"
                    + UUID.randomUUID() + "', '" + correlation + "', 'TREATMENT', 'input-ref-ab', '" + treatmentAttempt
                    + "', 'cfg-1', 'COMPLETED', 0.875000)");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms"
                     + " FROM measurement_ab_arm_outcome WHERE correlation_id = '" + correlation + "'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("arms"));
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        UUID taskIdentity = UUID.randomUUID();
        insertTaskIdentity(taskIdentity, "task-calibration");
        insertConfigurationWindow("cfg-complete", true);
        insertConfigurationWindow("cfg-open", false);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + UUID.randomUUID() + "', '" + taskIdentity + "', 1, 'worker-e',"
                    + " 100, 'COMPLETED', 'cfg-complete', '" + UUID.randomUUID() + "', 'input-ref-c1')");
            statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                    + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                    + " task_input_ref) VALUES ('" + UUID.randomUUID() + "', '" + taskIdentity + "', 2, 'worker-f',"
                    + " 200, 'COMPLETED', 'cfg-open', '" + UUID.randomUUID() + "', 'input-ref-c2')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT d.configuration_version"
                     + " FROM measurement_dispatch_attempt d"
                     + " JOIN measurement_configuration_window w"
                     + " ON w.configuration_version = d.configuration_version"
                     + " WHERE w.complete = TRUE")) {
            assertTrue(rs.next());
            assertEquals("cfg-complete", rs.getString("configuration_version"));
            assertTrue(!rs.next());
        }
    }

    @Test
    void unknownOutcomeIsRejected() throws SQLException {
        UUID taskIdentity = UUID.randomUUID();
        insertTaskIdentity(taskIdentity, "task-bad-outcome");
        insertConfigurationWindow("cfg-1", true);

        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO measurement_dispatch_attempt (dispatch_attempt_id, task_identity_id,"
                        + " attempt_ordinal, worker_id, duration_millis, outcome, configuration_version, correlation_id,"
                        + " task_input_ref) VALUES ('" + UUID.randomUUID() + "', '" + taskIdentity + "', 1, 'worker-g',"
                        + " 100, 'UNKNOWN', 'cfg-1', '" + UUID.randomUUID() + "', 'input-ref-bad')");
            }
        });
    }

    private void insertTaskIdentity(UUID id, String externalRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO measurement_task_identity (task_identity_id, external_task_ref)"
                    + " VALUES ('" + id + "', '" + externalRef + "')");
        }
    }

    private void insertConfigurationWindow(String version, boolean complete) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            if (complete) {
                statement.executeUpdate("INSERT INTO measurement_configuration_window"
                        + " (configuration_version, opened_at, closed_at, complete)"
                        + " VALUES ('" + version + "', TIMESTAMP '2026-11-29 00:00:00',"
                        + " TIMESTAMP '2026-11-29 12:00:00', TRUE)");
            } else {
                statement.executeUpdate("INSERT INTO measurement_configuration_window"
                        + " (configuration_version, opened_at, closed_at, complete)"
                        + " VALUES ('" + version + "', TIMESTAMP '2026-11-29 00:00:00', NULL, FALSE)");
            }
        }
    }
}
