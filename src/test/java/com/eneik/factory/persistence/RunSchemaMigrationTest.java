package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / stage_transition persistence slice.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and applies the
 * migration file directly, so the test asserts the shipped DDL rather than a hand-copied schema.
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_schema_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration(connection);
    }

    private static void applyMigration(Connection connection) throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)));
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String ddl = raw.trim();
                if (ddl.isEmpty() || ddl.startsWith("--")) {
                    continue;
                }
                statement.execute(ddl);
            }
        }
    }

    private UUID insertRun(String status) throws SQLException {
        UUID runId = UUID.randomUUID();
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (id, status, current_stage, last_heartbeat_at, stall_timeout_ms, version) "
                        + "VALUES (?, ?, ?, CURRENT_TIMESTAMP, ?, 0)")) {
            ps.setObject(1, runId);
            ps.setString(2, status);
            ps.setString(3, "STAGE_ONE");
            ps.setLong(4, 60_000L);
            ps.executeUpdate();
        }
        return runId;
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        UUID runId = insertRun("RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, "STAGE_ONE");
            ps.setString(3, "SUCCEEDED");
            ps.setLong(4, 1_234L);
            assertEquals(1, ps.executeUpdate());
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM stage_transition WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(runId, rs.getObject(1, UUID.class));
                assertEquals("STAGE_ONE", rs.getString(2));
                assertEquals("SUCCEEDED", rs.getString(3));
                assertEquals(1_234L, rs.getLong(4));
            }
        }
    }

    @Test
    void resumeReadsLatestSuccessfulStage() throws Exception {
        UUID runId = insertRun("RUNNING");
        insertTransition(runId, "STAGE_ONE", "SUCCEEDED");
        insertTransition(runId, "STAGE_TWO", "FAILED");
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY id DESC LIMIT 1")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("STAGE_ONE", rs.getString(1));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        UUID runId = insertRun("RUNNING");
        int first = casStatus(runId, "RUNNING", "COMPLETED", 0L);
        int second = casStatus(runId, "RUNNING", "FAILED", 0L);
        assertEquals(1, first);
        assertEquals(0, second);
        try (PreparedStatement ps = connection.prepareStatement("SELECT status, version FROM run WHERE id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("COMPLETED", rs.getString(1));
                assertEquals(1L, rs.getLong(2));
            }
        }
    }

    @Test
    void invalidOutcomeIsRejected() throws Exception {
        UUID runId = insertRun("RUNNING");
        assertThrows(SQLException.class, () -> insertTransition(runId, "STAGE_ONE", "MAYBE"));
    }

    @Test
    void transitionRequiresExistingRun() {
        assertThrows(SQLException.class, () -> insertTransition(UUID.randomUUID(), "STAGE_ONE", "SUCCEEDED"));
    }

    private void insertTransition(UUID runId, String stage, String outcome) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, 10L);
            ps.executeUpdate();
        }
    }

    private int casStatus(UUID runId, String expected, String next, long expectedVersion) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET status = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND status = ? AND version = ?")) {
            ps.setString(1, next);
            ps.setObject(2, runId);
            ps.setString(3, expected);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }
}
