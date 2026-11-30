package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the measurement evidence tables.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and applies the
 * migration file directly, so the test asserts the real DDL rather than a hand-written copy.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:measurement;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
                if (!trimmed.isEmpty()) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private long insertTaskIdentity(String ref) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO task_identity (external_ref) VALUES (?) RETURNING id")) {
            ps.setString(1, ref);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private long insertWindow(String version) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO configuration_window (config_version, opened_at) VALUES (?, CURRENT_TIMESTAMP) RETURNING id")) {
            ps.setString(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws Exception {
        long identity = insertTaskIdentity("task-6c57f82d");
        long window = insertWindow("cfg-1");

        try (var ps = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity_id, worker_id, attempt_no, outcome, duration_ms, configuration_window_id, started_at, finished_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")) {
            ps.setLong(1, identity);
            ps.setString(2, "worker-1");
            ps.setInt(3, 1);
            ps.setString(4, "FAILED");
            ps.setLong(5, 1200L);
            ps.setLong(6, window);
            ps.executeUpdate();

            ps.setLong(1, identity);
            ps.setString(2, "worker-2");
            ps.setInt(3, 2);
            ps.setString(4, "COMPLETED");
            ps.setLong(5, 900L);
            ps.setLong(6, window);
            ps.executeUpdate();
        }

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM dispatch_attempt WHERE task_identity_id = " + identity)) {
            rs.next();
            assertEquals(2, rs.getInt(1), "both attempts must be linked to one task identity");
        }
    }

    @Test
    void abArmsShareCorrelationIdAndInputReference() throws Exception {
        long identity = insertTaskIdentity("task-ab-1");
        long window = insertWindow("cfg-ab");

        try (var ps = connection.prepareStatement(
                "INSERT INTO ab_run (correlation_id, task_identity_id, task_input_ref, arm, worker_id, outcome, duration_ms, configuration_window_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (String arm : new String[] {"A", "B"}) {
                ps.setString(1, "corr-42");
                ps.setLong(2, identity);
                ps.setString(3, "input-ref-42");
                ps.setString(4, arm);
                ps.setString(5, "worker-" + arm);
                ps.setString(6, "COMPLETED");
                ps.setLong(7, 500L);
                ps.setLong(8, window);
                ps.executeUpdate();
            }
        }

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(DISTINCT task_input_ref) FROM ab_run WHERE correlation_id = 'corr-42'")) {
            rs.next();
            assertEquals(1, rs.getInt(1), "both arms must reference the identical task input");
        }
    }

    @Test
    void invalidOutcomeIsRejected() throws Exception {
        long identity = insertTaskIdentity("task-bad");
        long window = insertWindow("cfg-bad");

        try (var ps = connection.prepareStatement(
                "INSERT INTO dispatch_attempt (task_identity_id, worker_id, attempt_no, outcome, duration_ms, configuration_window_id, started_at, finished_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")) {
            ps.setLong(1, identity);
            ps.setString(2, "worker-x");
            ps.setInt(3, 1);
            ps.setString(4, "MAYBE");
            ps.setLong(5, 10L);
            ps.setLong(6, window);
            assertThrows(SQLException.class, ps::executeUpdate);
        }
    }
}
