package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement-evidence schema.
 *
 * <p>Runs the reserved migration against an in-memory H2 database in PostgreSQL
 * compatibility mode and asserts the acceptance criteria of the data slice:
 * dispatch records carry worker id, duration, outcome and configuration version;
 * A/B arms share a correlation id and task input reference; requeued attempts
 * link to one task identity; calibration reads only complete configuration
 * windows.
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws SQLException, IOException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String chunk : sql.split(";")) {
                String trimmed = chunk.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private static String readMigration() throws IOException {
        try (InputStream in = EvidenceSchemaMigrationTest.class
                .getClassLoader()
                .getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        insertAttempt("task-1", 1, "worker-a", 1200L, "SUCCEEDED", "cfg-1", "corr-1", "input-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, configuration_version "
                             + "FROM dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next(), "dispatch attempt must be persisted");
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("configuration_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        insertArm("corr-ab", "CONTROL", "input-42", "worker-a", 900L, "SUCCEEDED", "cfg-1");
        insertArm("corr-ab", "TREATMENT", "input-42", "worker-b", 800L, "FAILED", "cfg-1");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                        + "FROM ab_arm_outcome WHERE correlation_id = ?")) {
            ps.setString(1, "corr-ab");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("arms"), "both arms must be stored");
                assertEquals(1, rs.getInt("refs"), "both arms must share one task input reference");
            }
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws SQLException {
        insertAttempt("task-9", 1, "worker-a", 500L, "FAILED", "cfg-1", "corr-9", "input-9");
        insertAttempt("task-9", 2, "worker-b", 700L, "SUCCEEDED", "cfg-1", "corr-9", "input-9");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS attempts FROM dispatch_attempt WHERE task_identity = ?")) {
            ps.setString(1, "task-9");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("attempts"), "both attempts must link to one task identity");
            }
        }
    }

    @Test
    void calibrationViewReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        insertAttempt("task-c1", 1, "worker-a", 100L, "SUCCEEDED", "cfg-complete", "corr-c1", "input-c1");
        insertAttempt("task-c2", 1, "worker-b", 200L, "SUCCEEDED", "cfg-complete", "corr-c2", "input-c2");
        insertAttempt("task-i1", 1, "worker-c", 300L, "SUCCEEDED", "cfg-incomplete", "corr-i1", "input-i1");
        insertAttempt("task-i2", 1, "worker-d", 400L, "SUCCEEDED", "cfg-incomplete", null, null);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT configuration_version, COUNT(*) AS rows "
                             + "FROM calibration_evidence_window GROUP BY configuration_version")) {
            assertTrue(rs.next(), "complete window must be visible");
            assertEquals("cfg-complete", rs.getString("configuration_version"));
            assertEquals(2, rs.getInt("rows"));
            assertTrue(!rs.next(), "incomplete configuration window must be excluded");
        }
    }

    private void insertAttempt(
            String taskIdentity,
            int ordinal,
            String workerId,
            long durationMillis,
            String outcome,
            String configurationVersion,
            String correlationId,
            String taskInputRef) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity, attempt_ordinal, worker_id, "
                        + "duration_millis, outcome, configuration_version, correlation_id, task_input_ref) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, taskIdentity);
            ps.setInt(2, ordinal);
            ps.setString(3, workerId);
            ps.setLong(4, durationMillis);
            ps.setString(5, outcome);
            ps.setString(6, configurationVersion);
            ps.setString(7, correlationId);
            ps.setString(8, taskInputRef);
            ps.executeUpdate();
        }
    }

    private void insertArm(
            String correlationId,
            String arm,
            String taskInputRef,
            String workerId,
            long durationMillis,
            String outcome,
            String configurationVersion) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, worker_id, "
                        + "duration_millis, outcome, configuration_version) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, correlationId);
            ps.setString(2, arm);
            ps.setString(3, taskInputRef);
            ps.setString(4, workerId);
            ps.setLong(5, durationMillis);
            ps.setString(6, outcome);
            ps.setString(7, configurationVersion);
            ps.executeUpdate();
        }
    }
}
