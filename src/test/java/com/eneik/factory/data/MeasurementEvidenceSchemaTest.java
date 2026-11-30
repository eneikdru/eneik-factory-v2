package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Verifies the measurement-evidence schema: dispatch attempts keep worker id,
 * duration, outcome and the configuration version in force; Shadow A/B arms
 * share one correlation id and one task input reference; requeued attempts
 * stay linked to a single task identity; and calibration queries only see
 * records from a complete configuration window.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence_" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws IOException, SQLException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        insertAttempt("task-1", 1, "worker-a", 1200L, "SUCCEEDED", "cfg-1", null, null);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, config_version "
                             + "FROM dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        insertAbOutcome("corr-1", "CONTROL", "input-ref-1", "worker-a", 900L, "SUCCEEDED", "cfg-1");
        insertAbOutcome("corr-1", "TREATMENT", "input-ref-1", "worker-b", 800L, "SUCCEEDED", "cfg-1");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                        + "FROM ab_arm_outcome WHERE correlation_id = ?")) {
            ps.setString(1, "corr-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("arms"));
                assertEquals(1, rs.getInt("refs"));
            }
        }
    }

    @Test
    void requeuedAttemptsStayLinkedToOneTaskIdentity() throws SQLException {
        insertAttempt("task-2", 1, "worker-a", 500L, "FAILED", "cfg-1", null, null);
        insertAttempt("task-2", 2, "worker-b", 700L, "SUCCEEDED", "cfg-1", null, null);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS attempts FROM dispatch_attempt WHERE task_identity = ?")) {
            ps.setString(1, "task-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("attempts"));
            }
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        insertConfigWindow("cfg-open", "2026-01-01T00:00:00Z", null);
        insertConfigWindow("cfg-closed", "2026-01-01T00:00:00Z", "2026-01-02T00:00:00Z");
        insertAttempt("task-3", 1, "worker-a", 100L, "SUCCEEDED", "cfg-open", null, null);
        insertAttempt("task-4", 1, "worker-b", 200L, "SUCCEEDED", "cfg-closed", null, null);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT d.config_version FROM dispatch_attempt d "
                             + "JOIN config_window w ON w.config_version = d.config_version "
                             + "WHERE w.closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString("config_version"));
            assertFalse(rs.next(), "open configuration windows must be excluded");
        }
    }

    private void insertAttempt(String taskIdentity, int ordinal, String workerId, long duration,
                               String outcome, String configVersion, String correlationId,
                               String taskInputRef) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity, attempt_ordinal, worker_id, "
                        + "duration_millis, outcome, config_version, correlation_id, task_input_ref) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, taskIdentity);
            ps.setInt(2, ordinal);
            ps.setString(3, workerId);
            ps.setLong(4, duration);
            ps.setString(5, outcome);
            ps.setString(6, configVersion);
            ps.setString(7, correlationId);
            ps.setString(8, taskInputRef);
            ps.executeUpdate();
        }
    }

    private void insertAbOutcome(String correlationId, String arm, String taskInputRef,
                                 String workerId, long duration, String outcome,
                                 String configVersion) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, worker_id, "
                        + "duration_millis, outcome, config_version) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, correlationId);
            ps.setString(2, arm);
            ps.setString(3, taskInputRef);
            ps.setString(4, workerId);
            ps.setLong(5, duration);
            ps.setString(6, outcome);
            ps.setString(7, configVersion);
            ps.executeUpdate();
        }
    }

    private void insertConfigWindow(String configVersion, String openedAt, String closedAt)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO config_window (config_version, opened_at, closed_at) "
                        + "VALUES (?, CAST(? AS TIMESTAMP WITH TIME ZONE), "
                        + "CAST(? AS TIMESTAMP WITH TIME ZONE))")) {
            ps.setString(1, configVersion);
            ps.setString(2, openedAt);
            ps.setString(3, closedAt);
            ps.executeUpdate();
        }
    }
}
