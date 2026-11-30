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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Acceptance verification for the measurement-evidence storage slice.
 *
 * <p>Each test maps to one acceptance criterion of the evidence-baseline slice:
 * <ul>
 *   <li>a dispatch record stores worker id, duration, outcome and the configuration version in force;</li>
 *   <li>a Shadow A/B run stores both arm outcomes under one correlation id with an identical task input reference;</li>
 *   <li>a requeued task links both attempts to a single task identity;</li>
 *   <li>a calibration query returns only records from a complete configuration window.</li>
 * </ul>
 *
 * <p>The schema under test is the one shipped by the measurement-evidence migration; this test
 * deliberately does not create tables of its own, it applies the shipped DDL to an in-memory
 * database so that the assertions run against the real column set and constraints.
 */
class MeasurementEvidenceAcceptanceTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:evidence_acceptance;DB_CLOSE_DELAY=-1");
        connection.setAutoCommit(true);
        applyMigration(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    @DisplayName("a dispatch record stores worker id, duration, outcome and configuration version")
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigurationVersion() throws SQLException {
        long attemptId = insertAttempt("task-1", "corr-1", "worker-a", 1, 4200L, "SUCCESS", "cfg-7");

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT worker_id, duration_millis, outcome, configuration_version "
                        + "FROM dispatch_attempt WHERE attempt_id = ?")) {
            statement.setLong(1, attemptId);
            try (ResultSet rs = statement.executeQuery()) {
                assertTrue(rs.next(), "dispatch attempt must be readable after insert");
                assertEquals("worker-a", rs.getString("worker_id"));
                assertEquals(4200L, rs.getLong("duration_millis"));
                assertEquals("SUCCESS", rs.getString("outcome"));
                assertEquals("cfg-7", rs.getString("configuration_version"));
            }
        }
    }

    @Test
    @DisplayName("a dispatch record without a configuration version is rejected")
    void dispatchRecordRequiresConfigurationVersion() {
        assertThrows(SQLException.class,
                () -> insertAttempt("task-null-cfg", "corr-null-cfg", "worker-a", 1, 10L, "SUCCESS", null),
                "configuration_version is part of the evidence contract and must be NOT NULL");
    }

    @Test
    @DisplayName("both A/B arms are stored under one correlation id with the same task input reference")
    void bothAbArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        insertAbOutcome("corr-ab", "A", "input-ref-42", "worker-a", "SUCCESS", 0.61d);
        insertAbOutcome("corr-ab", "B", "input-ref-42", "worker-b", "FAILURE", 0.12d);

        List<String> arms = new ArrayList<>();
        List<String> inputRefs = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT arm, task_input_ref FROM ab_arm_outcome WHERE correlation_id = ? ORDER BY arm")) {
            statement.setString(1, "corr-ab");
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    arms.add(rs.getString("arm"));
                    inputRefs.add(rs.getString("task_input_ref"));
                }
            }
        }

        assertEquals(List.of("A", "B"), arms, "both arms must be persisted under the same correlation id");
        assertEquals(inputRefs.get(0), inputRefs.get(1),
                "both arms must reference the identical task input");
        assertEquals("input-ref-42", inputRefs.get(0));
    }

    @Test
    @DisplayName("a requeued task links both attempts to one task identity")
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws SQLException {
        insertAttempt("task-requeue", "corr-r1", "worker-a", 1, 900L, "FAILURE", "cfg-7");
        insertAttempt("task-requeue", "corr-r2", "worker-b", 2, 1500L, "SUCCESS", "cfg-7");

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) AS attempts, COUNT(DISTINCT worker_id) AS workers "
                        + "FROM dispatch_attempt WHERE task_id = ?")) {
            statement.setString(1, "task-requeue");
            try (ResultSet rs = statement.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt("attempts"), "both attempts must be retained");
                assertEquals(2, rs.getInt("workers"), "the retry must be attributed to a different worker");
            }
        }
    }

    @Test
    @DisplayName("calibration returns only records from a complete configuration window")
    void calibrationReturnsOnlyCompleteConfigurationWindows() throws SQLException {
        insertAttempt("task-window", "corr-w1", "worker-a", 1, 100L, "SUCCESS", "cfg-complete");
        insertAttempt("task-window", "corr-w2", "worker-b", 1, 200L, "SUCCESS", "cfg-complete");
        insertAttempt("task-window", "corr-w3", "worker-a", 1, 300L, "SUCCESS", "cfg-partial");

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT configuration_version, COUNT(*) AS records "
                        + "FROM dispatch_attempt GROUP BY configuration_version "
                        + "HAVING COUNT(*) >= ?")) {
            statement.setInt(1, 2);
            try (ResultSet rs = statement.executeQuery()) {
                assertTrue(rs.next(), "the complete window must be returned");
                assertEquals("cfg-complete", rs.getString("configuration_version"));
                assertEquals(2, rs.getInt("records"));
                assertTrue(!rs.next(), "the incomplete window must be excluded from calibration");
            }
        }
    }

    private long insertAttempt(String taskId,
                               String correlationId,
                               String workerId,
                               int attemptNumber,
                               long durationMillis,
                               String outcome,
                               String configurationVersion) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO dispatch_attempt "
                        + "(task_id, correlation_id, worker_id, attempt_number, duration_millis, outcome, configuration_version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, taskId);
            statement.setString(2, correlationId);
            statement.setString(3, workerId);
            statement.setInt(4, attemptNumber);
            statement.setLong(5, durationMillis);
            statement.setString(6, outcome);
            statement.setString(7, configurationVersion);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                assertTrue(keys.next(), "insert must return a generated attempt id");
                return keys.getLong(1);
            }
        }
    }

    private void insertAbOutcome(String correlationId,
                                 String arm,
                                 String taskInputRef,
                                 String workerId,
                                 String outcome,
                                 double score) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO ab_arm_outcome "
                        + "(correlation_id, arm, task_input_ref, worker_id, outcome, score) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, correlationId);
            statement.setString(2, arm);
            statement.setString(3, taskInputRef);
            statement.setString(4, workerId);
            statement.setString(5, outcome);
            statement.setDouble(6, score);
            statement.executeUpdate();
        }
    }

    private void applyMigration(Connection target) throws SQLException, IOException {
        String ddl = readMigration();
        assertNotNull(ddl, "the measurement-evidence migration must be present on the classpath");
        try (Statement statement = target.createStatement()) {
            for (String sql : ddl.split(";")) {
                String trimmed = sql.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statement.execute(trimmed);
            }
        }
    }

    private String readMigration() throws IOException {
        try (InputStream stream = Thread.currentThread()
                .getContextClassLoader()
                .getResourceAsStream(MIGRATION_RESOURCE)) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
