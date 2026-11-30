package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema tests for the measurement evidence baseline.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and applies the
 * migration file directly, so the assertions describe the shipped DDL rather than a hand-written
 * copy of it.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION_RESOURCE =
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

    private void applyMigration() throws Exception {
        String ddl = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String raw : ddl.split(";")) {
                String sql = stripComments(raw).trim();
                if (!sql.isEmpty()) {
                    statement.execute(sql);
                }
            }
        }
    }

    private static String readMigration() throws Exception {
        try (var stream = MeasurementEvidenceSchemaTest.class
                .getClassLoader()
                .getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(stream, "migration resource must be on the test classpath: " + MIGRATION_RESOURCE);
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static String stripComments(String sql) {
        StringBuilder out = new StringBuilder();
        for (String line : sql.split("\n")) {
            int idx = line.indexOf("--");
            out.append(idx >= 0 ? line.substring(0, idx) : line).append('\n');
        }
        return out.toString();
    }

    private long insertAttempt(
            String taskIdentity,
            String correlationId,
            Long priorAttemptId,
            String workerId,
            String outcome,
            String configVersion) throws SQLException {
        String sql = "INSERT INTO dispatch_attempt (task_identity, correlation_id, prior_attempt_id, "
                + "worker_id, pool_name, task_input_ref, outcome, duration_millis, config_version, "
                + "config_window_start, config_window_end, started_at, finished_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (var ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, taskIdentity);
            ps.setString(2, correlationId);
            if (priorAttemptId == null) {
                ps.setNull(3, java.sql.Types.BIGINT);
            } else {
                ps.setLong(3, priorAttemptId);
            }
            ps.setString(4, workerId);
            ps.setString(5, "LOCAL_AGY");
            ps.setString(6, "input-ref-" + taskIdentity);
            ps.setString(7, outcome);
            ps.setBigDecimal(8, new BigDecimal("1234.500"));
            ps.setString(9, configVersion);
            ps.setTimestamp(10, Timestamp.from(Instant.parse("2026-11-29T00:00:00Z")));
            ps.setTimestamp(11, Timestamp.from(Instant.parse("2026-11-29T06:00:00Z")));
            ps.setTimestamp(12, Timestamp.from(Instant.parse("2026-11-29T00:00:01Z")));
            ps.setTimestamp(13, Timestamp.from(Instant.parse("2026-11-29T00:00:02Z")));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                assertTrue(keys.next(), "identity key must be generated");
                return keys.getLong(1);
            }
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        long attemptId = insertAttempt("task-1", "corr-1", null, "worker-a", "SUCCEEDED", "cfg-7");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT worker_id, duration_millis, outcome, config_version FROM dispatch_attempt WHERE attempt_id = "
                                + attemptId)) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(0, new BigDecimal("1234.500").compareTo(rs.getBigDecimal("duration_millis")));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals("cfg-7", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptLinksToPriorAttemptUnderOneTaskIdentity() throws Exception {
        long first = insertAttempt("task-2", "corr-2", null, "worker-a", "FAILED", "cfg-7");
        long second = insertAttempt("task-2", "corr-2", first, "worker-b", "SUCCEEDED", "cfg-7");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) AS n FROM dispatch_attempt WHERE task_identity = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("n"));
        }

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT prior_attempt_id FROM dispatch_attempt WHERE attempt_id = " + second)) {
            assertTrue(rs.next());
            assertEquals(first, rs.getLong("prior_attempt_id"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws Exception {
        long control = insertAttempt("task-3", "corr-3", null, "worker-a", "SUCCEEDED", "cfg-7");
        long treatment = insertAttempt("task-3", "corr-3", null, "worker-b", "SUCCEEDED", "cfg-7");

        String sql = "INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, dispatch_attempt_id, "
                + "outcome, duration_millis, config_version, config_window_start, config_window_end, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (var ps = connection.prepareStatement(sql)) {
            for (Object[] row : new Object[][] {
                {"CONTROL", control}, {"TREATMENT", treatment}
            }) {
                ps.setString(1, "corr-3");
                ps.setString(2, (String) row[0]);
                ps.setString(3, "input-ref-task-3");
                ps.setLong(4, (Long) row[1]);
                ps.setString(5, "SUCCEEDED");
                ps.setBigDecimal(6, new BigDecimal("900.000"));
                ps.setString(7, "cfg-7");
                ps.setTimestamp(8, Timestamp.from(Instant.parse("2026-11-29T00:00:00Z")));
                ps.setTimestamp(9, Timestamp.from(Instant.parse("2026-11-29T06:00:00Z")));
                ps.setTimestamp(10, Timestamp.from(Instant.parse("2026-11-29T00:00:03Z")));
                ps.executeUpdate();
            }
        }

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(DISTINCT task_input_ref) AS refs, COUNT(*) AS n "
                                + "FROM ab_arm_outcome WHERE correlation_id = 'corr-3'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("n"));
            assertEquals(1, rs.getInt("refs"));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws Exception {
        long attempt = insertAttempt("task-4", "corr-4", null, "worker-a", "SUCCEEDED", "cfg-7");
        String sql = "INSERT INTO ab_arm_outcome (correlation_id, arm, task_input_ref, dispatch_attempt_id, "
                + "outcome, duration_millis, config_version, config_window_start, config_window_end, recorded_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (var ps = connection.prepareStatement(sql)) {
            ps.setString(1, "corr-4");
            ps.setString(2, "CONTROL");
            ps.setString(3, "input-ref-task-4");
            ps.setLong(4, attempt);
            ps.setString(5, "SUCCEEDED");
            ps.setBigDecimal(6, new BigDecimal("10.000"));
            ps.setString(7, "cfg-7");
            ps.setTimestamp(8, Timestamp.from(Instant.parse("2026-11-29T00:00:00Z")));
            ps.setTimestamp(9, Timestamp.from(Instant.parse("2026-11-29T06:00:00Z")));
            ps.setTimestamp(10, Timestamp.from(Instant.parse("2026-11-29T00:00:03Z")));
            ps.executeUpdate();
        }

        assertThrows(SQLException.class, () -> {
            try (var ps = connection.prepareStatement(sql)) {
                ps.setString(1, "corr-4");
                ps.setString(2, "CONTROL");
                ps.setString(3, "input-ref-task-4");
                ps.setLong(4, attempt);
                ps.setString(5, "FAILED");
                ps.setBigDecimal(6, new BigDecimal("11.000"));
                ps.setString(7, "cfg-7");
                ps.setTimestamp(8, Timestamp.from(Instant.parse("2026-11-29T00:00:00Z")));
                ps.setTimestamp(9, Timestamp.from(Instant.parse("2026-11-29T06:00:00Z")));
                ps.setTimestamp(10, Timestamp.from(Instant.parse("2026-11-29T00:00:04Z")));
                ps.executeUpdate();
            }
        });
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws Exception {
        insertAttempt("task-5", "corr-5", null, "worker-a", "SUCCEEDED", "cfg-7");

        String sql = "INSERT INTO dispatch_attempt (task_identity, correlation_id, worker_id, pool_name, "
                + "task_input_ref, outcome, duration_millis, config_version, config_window_start, "
                + "config_window_end, started_at, finished_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (var ps = connection.prepareStatement(sql)) {
            ps.setString(1, "task-6");
            ps.setString(2, "corr-6");
            ps.setString(3, "worker-a");
            ps.setString(4, "LOCAL_AGY");
            ps.setString(5, "input-ref-task-6");
            ps.setString(6, "SUCCEEDED");
            ps.setBigDecimal(7, new BigDecimal("5.000"));
            ps.setString(8, "cfg-8");
            ps.setTimestamp(9, Timestamp.from(Instant.parse("2026-11-29T07:00:00Z")));
            ps.setNull(10, java.sql.Types.TIMESTAMP);
            ps.setTimestamp(11, Timestamp.from(Instant.parse("2026-11-29T07:00:01Z")));
            ps.setTimestamp(12, Timestamp.from(Instant.parse("2026-11-29T07:00:02Z")));
            ps.executeUpdate();
        }

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) AS n FROM dispatch_attempt WHERE config_window_end IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("n"));
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws Exception {
        assertThrows(SQLException.class, () -> insertAttempt("task-7", "corr-7", null, "worker-a", "MAYBE", "cfg-7"));
    }
}
