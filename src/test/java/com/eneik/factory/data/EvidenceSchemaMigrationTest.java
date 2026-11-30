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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement evidence baseline.
 *
 * <p>Runs the migration against an in-memory H2 database and asserts the
 * acceptance criteria: dispatch attempts store worker id, duration, outcome and
 * configuration version; A/B arms share a correlation id and task input
 * reference; requeued attempts link to one task identity; calibration only sees
 * complete configuration windows.
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws IOException, SQLException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String fragment : sql.split(";")) {
                String trimmed = fragment.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private static String readMigration() throws IOException {
        try (InputStream in = EvidenceSchemaMigrationTest.class
                .getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void insertWindow(String version, boolean complete) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO configuration_window "
                        + "(configuration_version, opened_at, closed_at, is_complete) "
                        + "VALUES (?, CURRENT_TIMESTAMP, ?, ?)")) {
            ps.setString(1, version);
            if (complete) {
                ps.setTimestamp(2, new java.sql.Timestamp(System.currentTimeMillis()));
            } else {
                ps.setNull(2, java.sql.Types.TIMESTAMP);
            }
            ps.setBoolean(3, complete);
            ps.executeUpdate();
        }
    }

    private UUID insertTaskIdentity(String inputRef) throws SQLException {
        UUID id = UUID.randomUUID();
        try (var ps = connection.prepareStatement(
                "INSERT INTO evidence_task_identity (task_identity_id, task_input_ref) "
                        + "VALUES (?, ?)")) {
            ps.setObject(1, id);
            ps.setString(2, inputRef);
            ps.executeUpdate();
        }
        return id;
    }

    private UUID insertAttempt(UUID taskId, int ordinal, String workerId,
                               long durationMs, String outcome, String configVersion)
            throws SQLException {
        UUID attemptId = UUID.randomUUID();
        try (var ps = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (attempt_id, task_identity_id, attempt_ordinal, "
                        + "worker_id, started_at, finished_at, duration_ms, outcome, "
                        + "configuration_version) VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, "
                        + "CURRENT_TIMESTAMP, ?, ?, ?)")) {
            ps.setObject(1, attemptId);
            ps.setObject(2, taskId);
            ps.setInt(3, ordinal);
            ps.setString(4, workerId);
            ps.setLong(5, durationMs);
            ps.setString(6, outcome);
            ps.setString(7, configVersion);
            ps.executeUpdate();
        }
        return attemptId;
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws Exception {
        insertWindow("cfg-1", true);
        UUID taskId = insertTaskIdentity("input-ref-1");
        UUID attemptId = insertAttempt(taskId, 1, "worker-7", 1234L, "SUCCEEDED", "cfg-1");

        try (var ps = connection.prepareStatement(
                "SELECT worker_id, duration_ms, outcome, configuration_version "
                        + "FROM dispatch_attempt WHERE attempt_id = ?")) {
            ps.setObject(1, attemptId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("worker-7", rs.getString("worker_id"));
                assertEquals(1234L, rs.getLong("duration_ms"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals("cfg-1", rs.getString("configuration_version"));
            }
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        insertWindow("cfg-1", true);
        UUID taskId = insertTaskIdentity("input-ref-ab");
        UUID correlationId = UUID.randomUUID();

        for (String arm : new String[] {"A", "B"}) {
            try (var ps = connection.prepareStatement(
                    "INSERT INTO ab_arm_outcome (ab_outcome_id, correlation_id, arm, "
                            + "task_identity_id, task_input_ref, outcome, configuration_version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, correlationId);
                ps.setString(3, arm);
                ps.setObject(4, taskId);
                ps.setString(5, "input-ref-ab");
                ps.setString(6, "SUCCEEDED");
                ps.setString(7, "cfg-1");
                ps.executeUpdate();
            }
        }

        try (var ps = connection.prepareStatement(
                "SELECT COUNT(*) AS n, COUNT(DISTINCT task_input_ref) AS refs "
                        + "FROM ab_arm_outcome WHERE correlation_id = ?")) {
            ps.setObject(1, correlationId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("n"));
                assertEquals(1, rs.getInt("refs"));
            }
        }
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws Exception {
        insertWindow("cfg-1", true);
        UUID taskId = insertTaskIdentity("input-ref-requeue");
        insertAttempt(taskId, 1, "worker-1", 500L, "FAILED", "cfg-1");
        insertAttempt(taskId, 2, "worker-2", 700L, "SUCCEEDED", "cfg-1");

        try (var ps = connection.prepareStatement(
                "SELECT COUNT(*) AS n FROM dispatch_attempt WHERE task_identity_id = ?")) {
            ps.setObject(1, taskId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("n"));
            }
        }
    }

    @Test
    void calibrationViewExcludesIncompleteConfigurationWindows() throws Exception {
        insertWindow("cfg-complete", true);
        insertWindow("cfg-open", false);
        UUID taskId = insertTaskIdentity("input-ref-cal");
        insertAttempt(taskId, 1, "worker-1", 100L, "SUCCEEDED", "cfg-complete");
        insertAttempt(taskId, 2, "worker-2", 200L, "SUCCEEDED", "cfg-open");

        try (var ps = connection.prepareStatement(
                "SELECT configuration_version FROM calibration_evidence")) {
            try (ResultSet rs = ps.executeQuery()) {
                int rows = 0;
                while (rs.next()) {
                    assertEquals("cfg-complete", rs.getString("configuration_version"));
                    rows++;
                }
                assertEquals(1, rows);
            }
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws Exception {
        insertWindow("cfg-1", true);
        UUID taskId = insertTaskIdentity("input-ref-dup");
        UUID correlationId = UUID.randomUUID();

        try (var ps = connection.prepareStatement(
                "INSERT INTO ab_arm_outcome (ab_outcome_id, correlation_id, arm, "
                        + "task_identity_id, task_input_ref, outcome, configuration_version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, correlationId);
            ps.setString(3, "A");
            ps.setObject(4, taskId);
            ps.setString(5, "input-ref-dup");
            ps.setString(6, "SUCCEEDED");
            ps.setString(7, "cfg-1");
            ps.executeUpdate();
        }

        assertThrows(SQLException.class, () -> {
            try (var ps = connection.prepareStatement(
                    "INSERT INTO ab_arm_outcome (ab_outcome_id, correlation_id, arm, "
                            + "task_identity_id, task_input_ref, outcome, configuration_version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, correlationId);
                ps.setString(3, "A");
                ps.setObject(4, taskId);
                ps.setString(5, "input-ref-dup");
                ps.setString(6, "SUCCEEDED");
                ps.setString(7, "cfg-1");
                ps.executeUpdate();
            }
        });
    }
}
