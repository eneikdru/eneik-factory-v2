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
 * Focused schema tests for the measurement evidence tables.
 *
 * <p>Each test runs against an isolated in-memory H2 database seeded with the
 * same DDL as the Flyway migration, so the assertions exercise the real
 * constraints (FK, CHECK, UNIQUE) rather than application-side validation.
 */
class MeasurementEvidenceSchemaTest {

    private static final String DDL =
            "CREATE TABLE task_identity ("
                    + " task_identity_id VARCHAR(64) PRIMARY KEY,"
                    + " task_input_ref VARCHAR(128) NOT NULL,"
                    + " created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " CONSTRAINT uq_task_identity_input_ref UNIQUE (task_input_ref));"
                    + "CREATE TABLE configuration_window ("
                    + " config_version VARCHAR(64) PRIMARY KEY,"
                    + " window_started_at TIMESTAMP WITH TIME ZONE NOT NULL,"
                    + " window_closed_at TIMESTAMP WITH TIME ZONE NULL,"
                    + " CONSTRAINT ck_configuration_window_order"
                    + " CHECK (window_closed_at IS NULL OR window_closed_at >= window_started_at));"
                    + "CREATE TABLE dispatch_attempt ("
                    + " attempt_id VARCHAR(64) PRIMARY KEY,"
                    + " task_identity_id VARCHAR(64) NOT NULL,"
                    + " worker_id VARCHAR(64) NOT NULL,"
                    + " config_version VARCHAR(64) NOT NULL,"
                    + " attempt_ordinal INTEGER NOT NULL,"
                    + " started_at TIMESTAMP WITH TIME ZONE NOT NULL,"
                    + " duration_millis BIGINT NOT NULL,"
                    + " outcome VARCHAR(16) NOT NULL,"
                    + " CONSTRAINT fk_dispatch_attempt_task FOREIGN KEY (task_identity_id)"
                    + " REFERENCES task_identity (task_identity_id),"
                    + " CONSTRAINT fk_dispatch_attempt_config FOREIGN KEY (config_version)"
                    + " REFERENCES configuration_window (config_version),"
                    + " CONSTRAINT ck_dispatch_attempt_duration CHECK (duration_millis >= 0),"
                    + " CONSTRAINT ck_dispatch_attempt_ordinal CHECK (attempt_ordinal >= 1),"
                    + " CONSTRAINT ck_dispatch_attempt_outcome"
                    + " CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),"
                    + " CONSTRAINT uq_dispatch_attempt_ordinal UNIQUE (task_identity_id, attempt_ordinal));"
                    + "CREATE TABLE ab_run ("
                    + " correlation_id VARCHAR(64) PRIMARY KEY,"
                    + " task_identity_id VARCHAR(64) NOT NULL,"
                    + " task_input_ref VARCHAR(128) NOT NULL,"
                    + " config_version VARCHAR(64) NOT NULL,"
                    + " started_at TIMESTAMP WITH TIME ZONE NOT NULL,"
                    + " CONSTRAINT fk_ab_run_task FOREIGN KEY (task_identity_id)"
                    + " REFERENCES task_identity (task_identity_id),"
                    + " CONSTRAINT fk_ab_run_config FOREIGN KEY (config_version)"
                    + " REFERENCES configuration_window (config_version));"
                    + "CREATE TABLE ab_arm_outcome ("
                    + " correlation_id VARCHAR(64) NOT NULL,"
                    + " arm VARCHAR(8) NOT NULL,"
                    + " worker_id VARCHAR(64) NOT NULL,"
                    + " duration_millis BIGINT NOT NULL,"
                    + " outcome VARCHAR(16) NOT NULL,"
                    + " recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " CONSTRAINT fk_ab_arm_outcome_run FOREIGN KEY (correlation_id)"
                    + " REFERENCES ab_run (correlation_id),"
                    + " CONSTRAINT ck_ab_arm_outcome_arm CHECK (arm IN ('A', 'B')),"
                    + " CONSTRAINT ck_ab_arm_outcome_duration CHECK (duration_millis >= 0),"
                    + " CONSTRAINT ck_ab_arm_outcome_outcome"
                    + " CHECK (outcome IN ('SUCCEEDED', 'FAILED', 'ABANDONED')),"
                    + " CONSTRAINT uq_ab_arm_outcome_arm UNIQUE (correlation_id, arm));";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DDL.split(";")) {
                if (!ddl.isBlank()) {
                    statement.execute(ddl);
                }
            }
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        seedTask("t-1", "input-1");
        seedWindow("cfg-1");
        insertAttempt("a-1", "t-1", "worker-7", "cfg-1", 1, 1200L, "SUCCEEDED");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT worker_id, duration_millis, outcome, config_version"
                                + " FROM dispatch_attempt WHERE attempt_id = 'a-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws SQLException {
        seedTask("t-2", "input-2");
        seedWindow("cfg-1");
        insertAttempt("a-1", "t-2", "worker-1", "cfg-1", 1, 500L, "FAILED");
        insertAttempt("a-2", "t-2", "worker-2", "cfg-1", 2, 900L, "SUCCEEDED");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM dispatch_attempt WHERE task_identity_id = 't-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void duplicateAttemptOrdinalForSameTaskIsRejected() throws SQLException {
        seedTask("t-3", "input-3");
        seedWindow("cfg-1");
        insertAttempt("a-1", "t-3", "worker-1", "cfg-1", 1, 100L, "FAILED");

        assertThrows(SQLException.class,
                () -> insertAttempt("a-2", "t-3", "worker-2", "cfg-1", 1, 100L, "FAILED"));
    }

    @Test
    void abRunStoresBothArmsUnderOneCorrelationIdWithSameInputRef() throws SQLException {
        seedTask("t-4", "input-4");
        seedWindow("cfg-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ab_run (correlation_id, task_identity_id,"
                    + " task_input_ref, config_version, started_at) VALUES"
                    + " ('c-1', 't-4', 'input-4', 'cfg-1', CURRENT_TIMESTAMP)");
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, worker_id,"
                    + " duration_millis, outcome) VALUES ('c-1', 'A', 'worker-a', 800, 'SUCCEEDED')");
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, worker_id,"
                    + " duration_millis, outcome) VALUES ('c-1', 'B', 'worker-b', 950, 'FAILED')");
        }

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM ab_arm_outcome WHERE correlation_id = 'c-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT task_input_ref FROM ab_run WHERE correlation_id = 'c-1'")) {
            assertTrue(rs.next());
            assertEquals("input-4", rs.getString("task_input_ref"));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws SQLException {
        seedTask("t-5", "input-5");
        seedWindow("cfg-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ab_run (correlation_id, task_identity_id,"
                    + " task_input_ref, config_version, started_at) VALUES"
                    + " ('c-2', 't-5', 'input-5', 'cfg-1', CURRENT_TIMESTAMP)");
            statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, worker_id,"
                    + " duration_millis, outcome) VALUES ('c-2', 'A', 'worker-a', 800, 'SUCCEEDED')");
        }

        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO ab_arm_outcome (correlation_id, arm, worker_id,"
                        + " duration_millis, outcome) VALUES ('c-2', 'A', 'worker-x', 10, 'FAILED')");
            }
        });
    }

    @Test
    void calibrationQueryReturnsOnlyClosedConfigurationWindows() throws SQLException {
        seedTask("t-6", "input-6");
        seedWindow("cfg-closed");
        seedWindow("cfg-open");
        try (Statement statement = connection.createStatement()) {
            statement.execute("UPDATE configuration_window SET window_closed_at = CURRENT_TIMESTAMP"
                    + " WHERE config_version = 'cfg-closed'");
        }
        insertAttempt("a-1", "t-6", "worker-1", "cfg-closed", 1, 100L, "SUCCEEDED");
        insertAttempt("a-2", "t-6", "worker-2", "cfg-open", 2, 100L, "SUCCEEDED");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT d.config_version FROM dispatch_attempt d"
                                + " JOIN configuration_window w"
                                + " ON d.config_version = w.config_version"
                                + " WHERE w.window_closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString("config_version"));
            assertTrue(!rs.next());
        }
    }

    @Test
    void unknownConfigVersionIsRejectedByForeignKey() throws SQLException {
        seedTask("t-7", "input-7");

        assertThrows(SQLException.class,
                () -> insertAttempt("a-1", "t-7", "worker-1", "cfg-missing", 1, 100L, "SUCCEEDED"));
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws SQLException {
        seedTask("t-8", "input-8");
        seedWindow("cfg-1");

        assertThrows(SQLException.class,
                () -> insertAttempt("a-1", "t-8", "worker-1", "cfg-1", 1, 100L, "MAYBE"));
    }

    private void seedTask(String taskId, String inputRef) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO task_identity (task_identity_id, task_input_ref)"
                    + " VALUES ('" + taskId + "', '" + inputRef + "')");
        }
    }

    private void seedWindow(String configVersion) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO configuration_window (config_version, window_started_at)"
                    + " VALUES ('" + configVersion + "', CURRENT_TIMESTAMP)");
        }
    }

    private void insertAttempt(String attemptId, String taskId, String workerId,
            String configVersion, int ordinal, long durationMillis, String outcome)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO dispatch_attempt (attempt_id, task_identity_id,"
                    + " worker_id, config_version, attempt_ordinal, started_at,"
                    + " duration_millis, outcome) VALUES ('" + attemptId + "', '" + taskId
                    + "', '" + workerId + "', '" + configVersion + "', " + ordinal
                    + ", CURRENT_TIMESTAMP, " + durationMillis + ", '" + outcome + "')");
        }
    }
}
