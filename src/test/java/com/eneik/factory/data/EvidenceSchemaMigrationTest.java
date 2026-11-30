package com.eneik.factory.data;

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
 * Focused contract test for the pool evidence schema.
 *
 * <p>Runs the reserved Flyway migration against an in-memory H2 database in
 * PostgreSQL compatibility mode and asserts the acceptance criteria for the
 * evidence baseline slice.</p>
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_pool_evidence_tables.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa", "");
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
            for (String raw : sql.split(";")) {
                String stmt = raw.trim();
                if (stmt.isEmpty() || stmt.startsWith("--")) {
                    continue;
                }
                statement.execute(stmt);
            }
        }
    }

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must exist: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() throws SQLException {
        String sql = "INSERT INTO pool_dispatch_evidence "
                + "(task_identity, correlation_id, worker_id, task_input_ref, config_version, outcome, duration_ms, attempt_no) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "task-1");
            ps.setString(2, "corr-1");
            ps.setString(3, "worker-7");
            ps.setString(4, "input-ref-1");
            ps.setString(5, "cfg-2026-11");
            ps.setString(6, "SUCCESS");
            ps.setLong(7, 1234L);
            ps.setInt(8, 1);
            assertEquals(1, ps.executeUpdate());
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT worker_id, duration_ms, outcome, config_version FROM pool_dispatch_evidence")) {
            assertTrue(rs.next());
            assertEquals("worker-7", rs.getString("worker_id"));
            assertEquals(1234L, rs.getLong("duration_ms"));
            assertEquals("SUCCESS", rs.getString("outcome"));
            assertEquals("cfg-2026-11", rs.getString("config_version"));
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws SQLException {
        String sql = "INSERT INTO ab_run_outcome "
                + "(correlation_id, arm, task_input_ref, worker_id, config_version, outcome, duration_ms) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "corr-ab");
            ps.setString(2, "CONTROL");
            ps.setString(3, "input-ref-ab");
            ps.setString(4, "worker-a");
            ps.setString(5, "cfg-1");
            ps.setString(6, "SUCCESS");
            ps.setLong(7, 100L);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "corr-ab");
            ps.setString(2, "TREATMENT");
            ps.setString(3, "input-ref-ab");
            ps.setString(4, "worker-b");
            ps.setString(5, "cfg-1");
            ps.setString(6, "FAILURE");
            ps.setLong(7, 200L);
            ps.executeUpdate();
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) AS c, COUNT(DISTINCT task_input_ref) AS refs "
                             + "FROM ab_run_outcome WHERE correlation_id = 'corr-ab'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("c"));
            assertEquals(1, rs.getInt("refs"));
        }
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws SQLException {
        String sql = "INSERT INTO task_attempt "
                + "(task_identity, attempt_no, worker_id, config_version, outcome, duration_ms) "
                + "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "task-requeue");
            ps.setInt(2, 1);
            ps.setString(3, "worker-x");
            ps.setString(4, "cfg-1");
            ps.setString(5, "FAILURE");
            ps.setLong(6, 50L);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "task-requeue");
            ps.setInt(2, 2);
            ps.setString(3, "worker-y");
            ps.setString(4, "cfg-1");
            ps.setString(5, "SUCCESS");
            ps.setLong(6, 75L);
            ps.executeUpdate();
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) AS c FROM task_attempt WHERE task_identity = 'task-requeue'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt("c"));
        }
    }

    @Test
    void calibrationQueryFiltersByCompleteConfigWindow() throws SQLException {
        String sql = "INSERT INTO pool_dispatch_evidence "
                + "(task_identity, correlation_id, worker_id, task_input_ref, config_version, outcome, duration_ms, attempt_no) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "task-a");
            ps.setString(2, "corr-a");
            ps.setString(3, "worker-1");
            ps.setString(4, "input-a");
            ps.setString(5, "cfg-1");
            ps.setString(6, "SUCCESS");
            ps.setLong(7, 10L);
            ps.setInt(8, 1);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "task-b");
            ps.setString(2, "corr-b");
            ps.setString(3, "worker-2");
            ps.setString(4, "input-b");
            ps.setString(5, "cfg-2");
            ps.setString(6, "FAILURE");
            ps.setLong(7, 20L);
            ps.setInt(8, 1);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) AS c FROM pool_dispatch_evidence WHERE config_version = ?")) {
            ps.setString(1, "cfg-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt("c"));
            }
        }
    }
}
