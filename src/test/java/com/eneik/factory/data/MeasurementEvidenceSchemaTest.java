package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the measurement-evidence schema against the acceptance criteria:
 * dispatch records carry worker id, duration, outcome and configuration version;
 * A/B arms share one correlation id and one task input reference; requeued
 * attempts link to a single task identity; calibration queries can restrict to
 * a complete configuration window.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence;DB_CLOSE_DELAY=-1");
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

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        insertDispatch("task-1", 1, "worker-a", 1200L, "COMPLETED", "cfg-7", null, null);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_millis, outcome, configuration_version "
                             + "FROM dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next(), "dispatch record must exist");
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("configuration_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        insertAbArm("corr-1", "A", "input-ref-9", "worker-a", 900L, "COMPLETED", "cfg-7");
        insertAbArm("corr-1", "B", "input-ref-9", "worker-b", 1100L, "FAILED", "cfg-7");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                        + "FROM ab_arm_outcome WHERE correlation_id = ?")) {
            ps.setString(1, "corr-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("arms"));
                assertEquals(1, rs.getInt("refs"), "both arms must reference identical task input");
            }
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws SQLException {
        insertDispatch("task-2", 1, "worker-a", 500L, "FAILED", "cfg-7", null, null);
        insertDispatch("task-2", 2, "worker-b", 700L, "COMPLETED", "cfg-7", null, null);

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
    void duplicateAttemptNumberForSameTaskIsRejected() throws SQLException {
        insertDispatch("task-3", 1, "worker-a", 100L, "COMPLETED", "cfg-7", null, null);
        assertThrows(SQLException.class,
                () -> insertDispatch("task-3", 1, "worker-b", 100L, "COMPLETED", "cfg-7", null, null));
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindow() throws SQLException {
        insertDispatch("task-4", 1, "worker-a", 100L, "COMPLETED", "cfg-7", null, null);
        insertDispatch("task-5", 1, "worker-b", 100L, "COMPLETED", "cfg-8", null, null);

        List<String> identities = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT task_identity FROM dispatch_attempt WHERE configuration_version = ?")) {
            ps.setString(1, "cfg-7");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    identities.add(rs.getString("task_identity"));
                }
            }
        }
        assertEquals(List.of("task-4"), identities);
    }

    private void insertDispatch(String taskIdentity, int attemptNumber, String workerId,
                                long durationMillis, String outcome, String configurationVersion,
                                String correlationId, String taskInputRef) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity, attempt_number, worker_id, "
                        + "duration_millis, outcome, configuration_version, correlation_id, task_input_ref) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, taskIdentity);
            ps.setInt(2, attemptNumber);
            ps.setString(3, workerId);
            ps.setLong(4, durationMillis);
            ps.setString(5, outcome);
            ps.setString(6, configurationVersion);
            ps.setString(7, correlationId);
            ps.setString(8, taskInputRef);
            ps.executeUpdate();
        }
    }

    private void insertAbArm(String correlationId, String arm, String taskInputRef, String workerId,
                             long durationMillis, String outcome, String configurationVersion)
            throws SQLException {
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

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
