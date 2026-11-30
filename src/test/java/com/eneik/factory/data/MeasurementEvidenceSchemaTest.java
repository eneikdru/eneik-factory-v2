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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence schema.
 *
 * <p>Runs the Flyway migration SQL against an in-memory H2 database in
 * PostgreSQL compatibility mode and asserts the acceptance-criteria
 * invariants: dispatch evidence carries worker id, duration, outcome and
 * configuration version; A/B arms share a correlation id and input reference;
 * requeued attempts link to one task identity; calibration only sees complete
 * configuration windows; and the schema rejects contradictory evidence.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute(readMigration());
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        insertWindow("cfg-1", true);
        long taskId = insertTask("task-1", "input-1");
        insertAttempt(taskId, 1, "worker-7", "SUCCEEDED", 1200L, "cfg-1");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version "
                             + "FROM dispatch_attempt WHERE task_id = " + taskId)) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws Exception {
        insertWindow("cfg-1", true);
        long taskId = insertTask("task-ab", "input-ab");
        insertAbRun("corr-1", "A", taskId, "input-ab", "SUCCEEDED", 100L, "cfg-1");
        insertAbRun("corr-1", "B", taskId, "input-ab", "FAILED", 200L, "cfg-1");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(DISTINCT input_ref) AS refs, COUNT(*) AS arms "
                             + "FROM ab_run WHERE correlation_id = 'corr-1'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("refs"));
            assertEquals(2, rs.getInt("arms"));
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws Exception {
        insertWindow("cfg-1", true);
        long taskId = insertTask("task-requeue", "input-r");
        insertAttempt(taskId, 1, "worker-a", "FAILED", 50L, "cfg-1");
        insertAttempt(taskId, 2, "worker-b", "SUCCEEDED", 70L, "cfg-1");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) AS attempts FROM dispatch_attempt WHERE task_id = " + taskId)) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("attempts"));
        }
    }

    @Test
    void calibrationEvidenceExcludesOpenConfigurationWindows() throws Exception {
        insertWindow("cfg-closed", true);
        insertWindow("cfg-open", false);
        long taskId = insertTask("task-cal", "input-cal");
        insertAttempt(taskId, 1, "worker-a", "SUCCEEDED", 10L, "cfg-closed");
        insertAttempt(taskId, 2, "worker-b", "SUCCEEDED", 20L, "cfg-open");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT config_version FROM calibration_evidence")) {
            assertTrue(rs.next());
            assertEquals("cfg-closed", rs.getString("config_version"));
            assertTrue(!rs.next(), "open configuration window must not be visible");
        }
    }

    @Test
    void schemaRejectsContradictoryEvidence() throws Exception {
        insertWindow("cfg-1", true);
        long taskId = insertTask("task-bad", "input-bad");
        insertAttempt(taskId, 1, "worker-a", "SUCCEEDED", 10L, "cfg-1");

        assertThrows(SQLException.class,
                () -> insertAttempt(taskId, 1, "worker-b", "FAILED", 10L, "cfg-1"),
                "duplicate attempt number for one task must be rejected");
        assertThrows(SQLException.class,
                () -> insertAttempt(taskId, 2, "worker-b", "UNKNOWN", 10L, "cfg-1"),
                "unknown outcome must be rejected");
        assertThrows(SQLException.class,
                () -> insertAttempt(taskId, 3, "worker-b", "FAILED", -1L, "cfg-1"),
                "negative duration must be rejected");
    }

    private void insertWindow(String version, boolean closed) throws SQLException {
        String sql = closed
                ? "INSERT INTO configuration_window (config_version, opened_at, closed_at) "
                        + "VALUES ('" + version + "', TIMESTAMP '2026-01-01 00:00:00+00', "
                        + "TIMESTAMP '2026-01-02 00:00:00+00')"
                : "INSERT INTO configuration_window (config_version, opened_at) "
                        + "VALUES ('" + version + "', TIMESTAMP '2026-01-01 00:00:00+00')";
        try (Statement st = connection.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private long insertTask(String taskRef, String inputRef) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO dispatch_task (task_ref, input_ref) VALUES ('"
                    + taskRef + "', '" + inputRef + "')", Statement.RETURN_GENERATED_KEYS);
            try (ResultSet keys = st.getGeneratedKeys()) {
                assertTrue(keys.next());
                return keys.getLong(1);
            }
        }
    }

    private void insertAttempt(long taskId, int attemptNo, String workerId, String outcome,
                               long durationMs, String configVersion) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_id, attempt_no, worker_id, outcome, duration_ms, config_version, started_at) "
                    + "VALUES (" + taskId + ", " + attemptNo + ", '" + workerId + "', '" + outcome
                    + "', " + durationMs + ", '" + configVersion + "', "
                    + "TIMESTAMP '2026-01-01 12:00:00+00')");
        }
    }

    private void insertAbRun(String correlationId, String arm, long taskId, String inputRef,
                             String outcome, long durationMs, String configVersion)
            throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO ab_run "
                    + "(correlation_id, arm, task_id, input_ref, outcome, duration_ms, config_version) "
                    + "VALUES ('" + correlationId + "', '" + arm + "', " + taskId + ", '"
                    + inputRef + "', '" + outcome + "', " + durationMs + ", '"
                    + configVersion + "')");
        }
    }

    private static String readMigration() throws IOException {
        try (InputStream in = MeasurementEvidenceSchemaTest.class
                .getClassLoader()
                .getResourceAsStream("db/migration/V20261129223435304__measurement_evidence_schema.sql")) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
