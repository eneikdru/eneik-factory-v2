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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the measurement evidence baseline.
 *
 * <p>Runs the reserved migration against an in-memory H2 database in PostgreSQL
 * compatibility mode and asserts the acceptance-criteria invariants directly at
 * the storage layer: dispatch records carry worker id, duration, outcome and the
 * configuration version in force; both A/B arms share one correlation id and one
 * task input reference; requeued attempts share one task identity; and calibration
 * queries can restrict to a single configuration window.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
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

    private void applyMigration() throws IOException, SQLException {
        String sql;
        try (InputStream in = Thread.currentThread()
                .getContextClassLoader()
                .getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statement.execute(trimmed);
            }
        }
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigurationVersion() throws Exception {
        UUID attemptId = UUID.randomUUID();
        UUID taskIdentity = UUID.randomUUID();
        UUID windowId = UUID.randomUUID();

        insertDispatch(attemptId, taskIdentity, 1, "worker-7", "cfg-2026.11.29", windowId,
                "input-ref-1", "SUCCEEDED", 1234L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT worker_id, duration_millis, outcome, configuration_version "
                        + "FROM pool_dispatch_attempt WHERE attempt_id = ?")) {
            ps.setObject(1, attemptId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "dispatch record must be persisted");
                assertEquals("worker-7", rs.getString("worker_id"));
                assertEquals(1234L, rs.getLong("duration_millis"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals("cfg-2026.11.29", rs.getString("configuration_version"));
            }
        }
    }

    @Test
    void bothAbArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        UUID correlationId = UUID.randomUUID();
        UUID taskIdentity = UUID.randomUUID();
        UUID windowId = UUID.randomUUID();
        String inputRef = "input-ref-shadow-42";

        insertArm(UUID.randomUUID(), correlationId, "A", taskIdentity, inputRef, "worker-a",
                "cfg-2026.11.29", windowId, "SUCCEEDED", 0.75d);
        insertArm(UUID.randomUUID(), correlationId, "B", taskIdentity, inputRef, "worker-b",
                "cfg-2026.11.29", windowId, "FAILED", null);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS n, COUNT(DISTINCT task_input_ref) AS refs "
                        + "FROM ab_arm_outcome WHERE correlation_id = ?")) {
            ps.setObject(1, correlationId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("n"), "both arms must be stored under one correlation id");
                assertEquals(1, rs.getInt("refs"), "both arms must reference the identical task input");
            }
        }
    }

    @Test
    void requeuedAttemptsAreLinkedToOneTaskIdentity() throws Exception {
        UUID taskIdentity = UUID.randomUUID();
        UUID windowId = UUID.randomUUID();

        insertDispatch(UUID.randomUUID(), taskIdentity, 1, "worker-1", "cfg-1", windowId,
                "input-ref-9", "FAILED", null);
        insertDispatch(UUID.randomUUID(), taskIdentity, 2, "worker-2", "cfg-1", windowId,
                "input-ref-9", "SUCCEEDED", 900L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS n FROM pool_dispatch_attempt WHERE task_identity = ?")) {
            ps.setObject(1, taskIdentity);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("n"), "both attempts must be linked to one task identity");
            }
        }
    }

    @Test
    void calibrationQueryRestrictsToSingleConfigurationWindow() throws Exception {
        UUID taskIdentity = UUID.randomUUID();
        UUID windowOne = UUID.randomUUID();
        UUID windowTwo = UUID.randomUUID();

        insertDispatch(UUID.randomUUID(), taskIdentity, 1, "worker-1", "cfg-1", windowOne,
                "input-ref-1", "SUCCEEDED", 100L);
        insertDispatch(UUID.randomUUID(), UUID.randomUUID(), 1, "worker-2", "cfg-2", windowTwo,
                "input-ref-2", "SUCCEEDED", 200L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS n FROM pool_dispatch_attempt WHERE configuration_window_id = ?")) {
            ps.setObject(1, windowOne);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt("n"), "only records from the requested window may be returned");
            }
        }
    }

    @Test
    void duplicateArmWithinOneCorrelationIsRejected() throws Exception {
        UUID correlationId = UUID.randomUUID();
        UUID taskIdentity = UUID.randomUUID();
        UUID windowId = UUID.randomUUID();

        insertArm(UUID.randomUUID(), correlationId, "A", taskIdentity, "ref", "worker-a",
                "cfg-1", windowId, "SUCCEEDED", 0.5d);

        assertThrows(SQLException.class, () -> insertArm(UUID.randomUUID(), correlationId, "A",
                taskIdentity, "ref", "worker-a2", "cfg-1", windowId, "SUCCEEDED", 0.6d),
                "a correlation id may hold at most one outcome per arm");
    }

    private void insertDispatch(UUID attemptId, UUID taskIdentity, int ordinal, String workerId,
                                String configVersion, UUID windowId, String inputRef,
                                String outcome, Long durationMillis) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO pool_dispatch_attempt (attempt_id, task_identity, attempt_ordinal, "
                        + "worker_id, configuration_version, configuration_window_id, task_input_ref, "
                        + "started_at, finished_at, duration_millis, outcome) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, "
                        + "CASE WHEN ? IS NULL THEN NULL ELSE CURRENT_TIMESTAMP END, ?, ?)")) {
            ps.setObject(1, attemptId);
            ps.setObject(2, taskIdentity);
            ps.setInt(3, ordinal);
            ps.setString(4, workerId);
            ps.setString(5, configVersion);
            ps.setObject(6, windowId);
            ps.setString(7, inputRef);
            ps.setObject(8, durationMillis);
            if (durationMillis == null) {
                ps.setNull(9, java.sql.Types.BIGINT);
            } else {
                ps.setLong(9, durationMillis);
            }
            ps.setString(10, outcome);
            ps.executeUpdate();
        }
    }

    private void insertArm(UUID armOutcomeId, UUID correlationId, String arm, UUID taskIdentity,
                           String inputRef, String workerId, String configVersion, UUID windowId,
                           String outcome, Double score) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ab_arm_outcome (arm_outcome_id, correlation_id, arm, task_identity, "
                        + "task_input_ref, worker_id, configuration_version, configuration_window_id, "
                        + "started_at, finished_at, duration_millis, outcome, score) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 10, ?, ?)")) {
            ps.setObject(1, armOutcomeId);
            ps.setObject(2, correlationId);
            ps.setString(3, arm);
            ps.setObject(4, taskIdentity);
            ps.setString(5, inputRef);
            ps.setString(6, workerId);
            ps.setString(7, configVersion);
            ps.setObject(8, windowId);
            ps.setString(9, outcome);
            if (score == null) {
                ps.setNull(10, java.sql.Types.DOUBLE);
            } else {
                ps.setDouble(10, score);
            }
            ps.executeUpdate();
        }
    }
}
