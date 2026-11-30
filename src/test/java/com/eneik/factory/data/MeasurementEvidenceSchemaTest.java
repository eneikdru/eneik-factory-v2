package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Verifies the measurement evidence schema: dispatch attempts and A/B arm outcomes.
 * Runs against an in-memory H2 database in PostgreSQL compatibility mode.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute(readMigration());
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private static String readMigration() throws IOException {
        try (InputStream in = MeasurementEvidenceSchemaTest.class
                .getClassLoader().getResourceAsStream(MIGRATION)) {
            if (in == null) {
                throw new IOException("Migration not found on classpath: " + MIGRATION);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_identity, correlation_id, attempt_number, worker_id, "
                    + " duration_millis, outcome, config_version, task_input_ref) "
                    + "VALUES ('task-1', 'corr-1', 1, 'worker-7', 1234, 'COMPLETED', "
                    + "        'cfg-2026-11-29', 'input-ref-1')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT worker_id, duration_millis, outcome, "
                     + "config_version FROM dispatch_attempt WHERE task_identity = 'task-1'")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_millis"));
            assertEquals("COMPLETED", rs.getString("outcome"));
            assertEquals("cfg-2026-11-29", rs.getString("config_version"));
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_identity, correlation_id, attempt_number, worker_id, "
                    + " duration_millis, outcome, config_version, task_input_ref) "
                    + "VALUES ('task-2', 'corr-2', 1, 'worker-a', 500, 'FAILED', "
                    + "        'cfg-1', 'input-ref-2')");
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_identity, correlation_id, attempt_number, worker_id, "
                    + " duration_millis, outcome, config_version, task_input_ref) "
                    + "VALUES ('task-2', 'corr-2', 2, 'worker-b', 700, 'COMPLETED', "
                    + "        'cfg-1', 'input-ref-2')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM dispatch_attempt "
                     + "WHERE task_identity = 'task-2'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, arm, task_input_ref, worker_id, duration_millis, "
                    + " outcome, config_version) "
                    + "VALUES ('corr-ab', 'A', 'input-ref-ab', 'worker-a', 100, 'COMPLETED', 'cfg-1')");
            st.executeUpdate("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, arm, task_input_ref, worker_id, duration_millis, "
                    + " outcome, config_version) "
                    + "VALUES ('corr-ab', 'B', 'input-ref-ab', 'worker-b', 120, 'COMPLETED', 'cfg-1')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(DISTINCT task_input_ref) "
                     + "FROM ab_arm_outcome WHERE correlation_id = 'corr-ab'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void duplicateArmForSameCorrelationIsRejected() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO ab_arm_outcome "
                    + "(correlation_id, arm, task_input_ref, worker_id, duration_millis, "
                    + " outcome, config_version) "
                    + "VALUES ('corr-dup', 'A', 'input-ref-dup', 'worker-a', 100, 'COMPLETED', 'cfg-1')");
        }
        assertThrows(SQLException.class, () -> {
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("INSERT INTO ab_arm_outcome "
                        + "(correlation_id, arm, task_input_ref, worker_id, duration_millis, "
                        + " outcome, config_version) "
                        + "VALUES ('corr-dup', 'A', 'input-ref-dup', 'worker-c', 90, 'COMPLETED', 'cfg-1')");
            }
        });
    }

    @Test
    void calibrationQueryFiltersByConfigVersionWindow() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_identity, correlation_id, attempt_number, worker_id, "
                    + " duration_millis, outcome, config_version, task_input_ref) "
                    + "VALUES ('task-3', 'corr-3', 1, 'worker-x', 10, 'COMPLETED', 'cfg-old', 'ref-3')");
            st.executeUpdate("INSERT INTO dispatch_attempt "
                    + "(task_identity, correlation_id, attempt_number, worker_id, "
                    + " duration_millis, outcome, config_version, task_input_ref) "
                    + "VALUES ('task-4', 'corr-4', 1, 'worker-y', 20, 'COMPLETED', 'cfg-new', 'ref-4')");
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM dispatch_attempt "
                     + "WHERE config_version = 'cfg-new'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }
}
