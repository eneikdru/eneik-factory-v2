package com.eneik.factory.measurement;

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
 * Focused schema verification for the measurement evidence migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration text is exercised as written, without requiring a live PostgreSQL server
 * in CI. The assertions map one-to-one onto the slice's acceptance criteria.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION_PATH =
            "src/main/resources/db/migration/V20261129223435304__measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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

    private static String readMigration() throws IOException {
        try (InputStream in = java.nio.file.Files.newInputStream(java.nio.file.Path.of(MIGRATION_PATH))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void insertConfigWindow(String version, boolean complete) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO measurement_config_window "
                        + "(config_version, window_started_at, window_closed_at, is_complete) "
                        + "VALUES (?, TIMESTAMP '2026-11-01 00:00:00+00', "
                        + "CASE WHEN ? THEN TIMESTAMP '2026-11-02 00:00:00+00' ELSE NULL END, ?)")) {
            ps.setString(1, version);
            ps.setBoolean(2, complete);
            ps.setBoolean(3, complete);
            ps.executeUpdate();
        }
    }

    private UUID insertTaskIdentity(String inputRef) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO measurement_task_identity (task_identity_id, task_input_ref) VALUES (?, ?)")) {
            ps.setObject(1, id);
            ps.setString(2, inputRef);
            ps.executeUpdate();
        }
        return id;
    }

    private void insertAttempt(
            UUID taskIdentityId,
            UUID correlationId,
            int attemptNumber,
            String workerId,
            long durationMs,
            String outcome,
            String configVersion,
            String abArm) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO measurement_dispatch_attempt "
                        + "(attempt_id, task_identity_id, correlation_id, attempt_number, worker_id, "
                        + "duration_ms, outcome, config_version, ab_arm) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, taskIdentityId);
            ps.setObject(3, correlationId);
            ps.setInt(4, attemptNumber);
            ps.setString(5, workerId);
            ps.setLong(6, durationMs);
            ps.setString(7, outcome);
            ps.setString(8, configVersion);
            ps.setString(9, abArm);
            ps.executeUpdate();
        }
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        insertConfigWindow("cfg-1", true);
        UUID task = insertTaskIdentity("input-ref-1");
        UUID correlation = UUID.randomUUID();

        insertAttempt(task, correlation, 1, "worker-7", 1234L, "completed", "cfg-1", null);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT worker_id, duration_ms, outcome, config_version "
                        + "FROM measurement_dispatch_attempt WHERE task_identity_id = ?")) {
            ps.setObject(1, task);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "dispatch record must exist");
                assertEquals("worker-7", rs.getString("worker_id"));
                assertEquals(1234L, rs.getLong("duration_ms"));
                assertEquals("completed", rs.getString("outcome"));
                assertEquals("cfg-1", rs.getString("config_version"));
            }
        }
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndInputReference() throws SQLException {
        insertConfigWindow("cfg-1", true);
        UUID task = insertTaskIdentity("input-ref-ab");
        UUID correlation = UUID.randomUUID();

        insertAttempt(task, correlation, 1, "worker-a", 900L, "completed", "cfg-1", "control");
        insertAttempt(task, correlation, 2, "worker-b", 1100L, "completed", "cfg-1", "treatment");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(DISTINCT a.correlation_id) AS corr_count, "
                        + "COUNT(DISTINCT t.task_input_ref) AS input_count, "
                        + "COUNT(*) AS arm_count "
                        + "FROM measurement_dispatch_attempt a "
                        + "JOIN measurement_task_identity t ON t.task_identity_id = a.task_identity_id "
                        + "WHERE a.task_identity_id = ?")) {
            ps.setObject(1, task);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt("corr_count"), "both arms share one correlation id");
                assertEquals(1, rs.getInt("input_count"), "both arms share one task input reference");
                assertEquals(2, rs.getInt("arm_count"), "both arms are stored");
            }
        }
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws SQLException {
        insertConfigWindow("cfg-1", true);
        UUID task = insertTaskIdentity("input-ref-requeue");
        UUID correlation = UUID.randomUUID();

        insertAttempt(task, correlation, 1, "worker-a", 500L, "failed", "cfg-1", null);
        insertAttempt(task, correlation, 2, "worker-b", 700L, "completed", "cfg-1", null);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS attempts, COUNT(DISTINCT task_identity_id) AS identities "
                        + "FROM measurement_dispatch_attempt WHERE task_identity_id = ?")) {
            ps.setObject(1, task);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("attempts"));
                assertEquals(1, rs.getInt("identities"), "both attempts share one task identity");
            }
        }
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        insertConfigWindow("cfg-complete", true);
        insertConfigWindow("cfg-open", false);
        UUID task = insertTaskIdentity("input-ref-calibration");
        UUID correlation = UUID.randomUUID();

        insertAttempt(task, correlation, 1, "worker-a", 400L, "completed", "cfg-complete", null);
        insertAttempt(task, correlation, 2, "worker-b", 600L, "completed", "cfg-open", null);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT a.config_version FROM measurement_dispatch_attempt a "
                        + "JOIN measurement_config_window w "
                        + "ON w.config_version = a.config_version "
                        + "WHERE w.is_complete = TRUE")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "at least one complete-window record must be returned");
                assertEquals("cfg-complete", rs.getString("config_version"));
                assertTrue(!rs.next(), "open configuration windows must be excluded");
            }
        }
    }

    @Test
    void outcomeTransitionIsAtomicallyGuarded() throws SQLException {
        insertConfigWindow("cfg-1", true);
        UUID task = insertTaskIdentity("input-ref-guarded");
        UUID correlation = UUID.randomUUID();
        insertAttempt(task, correlation, 1, "worker-a", 300L, "requeued", "cfg-1", null);

        int updated;
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE measurement_dispatch_attempt SET outcome = ? "
                        + "WHERE task_identity_id = ? AND attempt_number = ? AND outcome = ?")) {
            ps.setString(1, "completed");
            ps.setObject(2, task);
            ps.setInt(3, 1);
            ps.setString(4, "requeued");
            updated = ps.executeUpdate();
        }
        assertEquals(1, updated, "guarded transition from requeued to completed must apply once");

        int secondUpdate;
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE measurement_dispatch_attempt SET outcome = ? "
                        + "WHERE task_identity_id = ? AND attempt_number = ? AND outcome = ?")) {
            ps.setString(1, "failed");
            ps.setObject(2, task);
            ps.setInt(3, 1);
            ps.setString(4, "requeued");
            secondUpdate = ps.executeUpdate();
        }
        assertEquals(0, secondUpdate, "a stale guarded transition must not resurrect finished work");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT outcome FROM measurement_dispatch_attempt "
                        + "WHERE task_identity_id = ? AND attempt_number = ?")) {
            ps.setObject(1, task);
            ps.setInt(2, 1);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertNotNull(rs.getString("outcome"));
                assertEquals("completed", rs.getString("outcome"));
            }
        }
    }
}
