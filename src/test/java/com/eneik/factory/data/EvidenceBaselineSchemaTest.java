package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement evidence baseline.
 *
 * <p>Runs the migration against an in-memory H2 database and asserts the
 * acceptance criteria of the data slice: dispatch records carry worker id,
 * duration, outcome and configuration version; A/B arms share a correlation id
 * and the identical task input reference; requeued attempts link to one task
 * identity; calibration reads only complete configuration windows.
 */
class EvidenceBaselineSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence_baseline;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM '" + MIGRATION + "'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        insertConfigWindow("cfg-1", Instant.parse("2026-01-01T00:00:00Z"), null);
        insertTaskIdentity("task-1", "input-ref-1");
        insertAttempt("att-1", "task-1", "worker-7", 1, 1234L, "SUCCESS", "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version "
                             + "FROM evidence_dispatch_attempt WHERE attempt_id = 'att-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("SUCCESS", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        insertConfigWindow("cfg-1", Instant.parse("2026-01-01T00:00:00Z"), null);
        insertTaskIdentity("task-1", "input-ref-1");
        insertAttempt("att-a", "task-1", "worker-a", 1, 100L, "SUCCESS", "cfg-1");
        insertAttempt("att-b", "task-1", "worker-b", 2, 200L, "FAILURE", "cfg-1");
        insertAbArm("arm-a", "corr-1", "A", "input-ref-1", "att-a", "SUCCESS", 100L, "cfg-1");
        insertAbArm("arm-b", "corr-1", "B", "input-ref-1", "att-b", "FAILURE", 200L, "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS arms "
                             + "FROM evidence_ab_arm_outcome WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("arms"));
            assertEquals(1, rs.getInt("refs"));
        }
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws Exception {
        insertConfigWindow("cfg-1", Instant.parse("2026-01-01T00:00:00Z"), null);
        insertTaskIdentity("task-1", "input-ref-1");
        insertAttempt("att-1", "task-1", "worker-a", 1, 100L, "FAILURE", "cfg-1");
        insertAttempt("att-2", "task-1", "worker-b", 2, 150L, "SUCCESS", "cfg-1");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM evidence_dispatch_attempt "
                             + "WHERE task_identity_id = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void calibrationViewReturnsOnlyCompleteConfigurationWindows() throws Exception {
        insertConfigWindow("cfg-open", Instant.parse("2026-01-01T00:00:00Z"), null);
        insertConfigWindow("cfg-closed", Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z"));
        insertTaskIdentity("task-1", "input-ref-1");
        insertAttempt("att-open", "task-1", "worker-a", 1, 100L, "SUCCESS", "cfg-open");
        insertAttempt("att-closed", "task-1", "worker-b", 2, 200L, "SUCCESS", "cfg-closed");

        List<String> configs = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT config_version FROM evidence_calibration_dispatch")) {
            while (rs.next()) {
                configs.add(rs.getString("config_version"));
            }
        }
        assertEquals(List.of("cfg-closed"), configs);
    }

    @Test
    void attemptRequiresExistingTaskIdentity() {
        assertThrows(SQLException.class, () -> {
            insertConfigWindow("cfg-1", Instant.parse("2026-01-01T00:00:00Z"), null);
            insertAttempt("att-orphan", "missing-task", "worker-a", 1, 10L, "SUCCESS", "cfg-1");
        });
    }

    private void insertConfigWindow(String version, Instant openedAt, Instant closedAt) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO evidence_config_window (config_version, opened_at, closed_at) VALUES (?, ?, ?)")) {
            ps.setString(1, version);
            ps.setTimestamp(2, Timestamp.from(openedAt));
            ps.setTimestamp(3, closedAt == null ? null : Timestamp.from(closedAt));
            ps.executeUpdate();
        }
    }

    private void insertTaskIdentity(String id, String inputRef) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO evidence_task_identity (task_identity_id, task_input_ref) VALUES (?, ?)")) {
            ps.setString(1, id);
            ps.setString(2, inputRef);
            ps.executeUpdate();
        }
    }

    private void insertAttempt(String attemptId, String taskId, String workerId, int attemptNo,
                               long durationMs, String outcome, String configVersion) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO evidence_dispatch_attempt (attempt_id, task_identity_id, worker_id, "
                        + "attempt_no, duration_ms, outcome, config_version, started_at, finished_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, attemptId);
            ps.setString(2, taskId);
            ps.setString(3, workerId);
            ps.setInt(4, attemptNo);
            ps.setLong(5, durationMs);
            ps.setString(6, outcome);
            ps.setString(7, configVersion);
            ps.setTimestamp(8, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            ps.setTimestamp(9, Timestamp.from(Instant.parse("2026-01-01T00:00:01Z")));
            ps.executeUpdate();
        }
    }

    private void insertAbArm(String id, String correlationId, String arm, String inputRef,
                             String attemptId, String outcome, long durationMs, String configVersion)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO evidence_ab_arm_outcome (arm_outcome_id, correlation_id, arm, "
                        + "task_input_ref, attempt_id, outcome, duration_ms, config_version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, id);
            ps.setString(2, correlationId);
            ps.setString(3, arm);
            ps.setString(4, inputRef);
            ps.setString(5, attemptId);
            ps.setString(6, outcome);
            ps.setLong(7, durationMs);
            ps.setString(8, configVersion);
            ps.executeUpdate();
        }
    }
}
