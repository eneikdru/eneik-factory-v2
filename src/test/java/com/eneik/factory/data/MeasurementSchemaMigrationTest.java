package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * Focused schema verification for the measurement evidence baseline migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the migration SQL directly, so the test asserts the schema contract
 * (columns, constraints, uniqueness) rather than the migration runner.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223435304__measurement_evidence_baseline.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:measurement_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql = new String(
                getClass().getClassLoader().getResourceAsStream(MIGRATION_RESOURCE).readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    st.execute(trimmed);
                }
            }
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        UUID taskId = UUID.randomUUID();
        insertTaskIdentity(taskId, "input-ref-1");
        insertDispatchAttempt(UUID.randomUUID(), taskId, "worker-a", "completed", 1200L, "cfg-1");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM dispatch_attempt")) {
            assertTrue(rs.next());
            assertEquals("worker-a", rs.getString("worker_id"));
            assertEquals(1200L, rs.getLong("duration_ms"));
            assertEquals("completed", rs.getString("outcome"));
            assertEquals("cfg-1", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws Exception {
        UUID taskId = UUID.randomUUID();
        insertTaskIdentity(taskId, "input-ref-2");
        insertDispatchAttempt(UUID.randomUUID(), taskId, "worker-a", "failed", 500L, "cfg-1");
        insertDispatchAttempt(UUID.randomUUID(), taskId, "worker-b", "completed", 900L, "cfg-1");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM dispatch_attempt WHERE task_identity_id = '" + taskId + "'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputRef() throws Exception {
        UUID correlationId = UUID.randomUUID();
        insertAbArm(UUID.randomUUID(), correlationId, "control", "input-ref-3", "worker-a", "completed", 100L, "cfg-1");
        insertAbArm(UUID.randomUUID(), correlationId, "treatment", "input-ref-3", "worker-b", "completed", 110L, "cfg-1");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) FROM ab_arm_outcome WHERE correlation_id = '" + correlationId + "'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws Exception {
        UUID correlationId = UUID.randomUUID();
        insertAbArm(UUID.randomUUID(), correlationId, "control", "input-ref-4", "worker-a", "completed", 100L, "cfg-1");
        assertThrows(SQLException.class, () ->
                insertAbArm(UUID.randomUUID(), correlationId, "control", "input-ref-4", "worker-b", "completed", 120L, "cfg-1"));
    }

    @Test
    void calibrationQueryReturnsOnlyClosedConfigWindows() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("INSERT INTO config_window (config_version, opened_at, closed_at) "
                    + "VALUES ('cfg-closed', now(), now())");
            st.execute("INSERT INTO config_window (config_version, opened_at, closed_at) "
                    + "VALUES ('cfg-open', now(), NULL)");
        }

        UUID taskId = UUID.randomUUID();
        insertTaskIdentity(taskId, "input-ref-5");
        insertDispatchAttempt(UUID.randomUUID(), taskId, "worker-a", "completed", 100L, "cfg-closed");
        insertDispatchAttempt(UUID.randomUUID(), taskId, "worker-b", "completed", 100L, "cfg-open");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM dispatch_attempt d "
                             + "JOIN config_window w ON w.config_version = d.config_version "
                             + "WHERE w.closed_at IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    private void insertTaskIdentity(UUID id, String inputRef) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO task_identity (id, task_input_ref) VALUES (?, ?)")) {
            ps.setObject(1, id);
            ps.setString(2, inputRef);
            ps.executeUpdate();
        }
    }

    private void insertDispatchAttempt(UUID id, UUID taskId, String workerId, String outcome,
                                       long durationMs, String configVersion) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (id, task_identity_id, worker_id, outcome, duration_ms, "
                        + "config_version, started_at, finished_at) VALUES (?, ?, ?, ?, ?, ?, now(), now())")) {
            ps.setObject(1, id);
            ps.setObject(2, taskId);
            ps.setString(3, workerId);
            ps.setString(4, outcome);
            ps.setLong(5, durationMs);
            ps.setString(6, configVersion);
            ps.executeUpdate();
        }
    }

    private void insertAbArm(UUID id, UUID correlationId, String arm, String inputRef,
                             String workerId, String outcome, long durationMs,
                             String configVersion) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO ab_arm_outcome (id, correlation_id, arm, task_input_ref, worker_id, "
                        + "outcome, duration_ms, config_version) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, id);
            ps.setObject(2, correlationId);
            ps.setString(3, arm);
            ps.setString(4, inputRef);
            ps.setString(5, workerId);
            ps.setString(6, outcome);
            ps.setLong(7, durationMs);
            ps.setString(8, configVersion);
            ps.executeUpdate();
        }
    }
}
