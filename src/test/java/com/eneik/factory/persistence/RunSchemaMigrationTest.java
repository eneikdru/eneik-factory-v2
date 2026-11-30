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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / stage_transition migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and applies the
 * migration file directly, so the test asserts the real DDL rather than a hand-copied schema.
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_schema_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String ddl = stripComments(raw).trim();
                if (!ddl.isEmpty()) {
                    statement.execute(ddl);
                }
            }
        }
    }

    private static String stripComments(String sql) {
        StringBuilder out = new StringBuilder();
        for (String line : sql.split("\\R")) {
            int idx = line.indexOf("--");
            out.append(idx >= 0 ? line.substring(0, idx) : line).append('\n');
        }
        return out.toString();
    }

    private void insertRun(UUID runId, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (id, status, current_stage) VALUES (?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, status);
            ps.setString(3, "STAGE_ONE");
            ps.executeUpdate();
        }
    }

    private void insertTransition(UUID runId, String stage, int attempt, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (id, run_id, stage, attempt, outcome, duration_ms) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, runId);
            ps.setString(3, stage);
            ps.setInt(4, attempt);
            ps.setString(5, outcome);
            ps.setLong(6, durationMs);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(runId, "STAGE_ONE", 1, "SUCCEEDED", 1234L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM stage_transition WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "transition row must exist");
                assertEquals(runId, rs.getObject("run_id", UUID.class));
                assertEquals("STAGE_ONE", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1234L, rs.getLong("duration_ms"));
            }
        }
    }

    @Test
    void completedStageCannotBeRecordedTwiceForSameAttempt() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(runId, "STAGE_ONE", 1, "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "STAGE_ONE", 1, "SUCCEEDED", 20L),
                "unique (run_id, stage, attempt) must reject a repeated completed stage");
    }

    @Test
    void compareAndSwapUpdateRejectsStaleVersion() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        int first = casUpdate(runId, 0L, "COMPLETED");
        assertEquals(1, first, "first CAS with the current version must win");

        int stale = casUpdate(runId, 0L, "FAILED");
        assertEquals(0, stale, "stale CAS must not overwrite the newer state");

        try (PreparedStatement ps = connection.prepareStatement("SELECT status, version FROM run WHERE id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("COMPLETED", rs.getString("status"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    private int casUpdate(UUID runId, long expectedVersion, String newStatus) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET status = ?, version = version + 1 WHERE id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setObject(2, runId);
            ps.setLong(3, expectedVersion);
            return ps.executeUpdate();
        }
    }

    @Test
    void stalledRunRequiresStallReason() throws Exception {
        UUID runId = UUID.randomUUID();
        assertThrows(SQLException.class,
                () -> insertRun(runId, "STALLED"),
                "a STALLED run must carry a stall reason");
    }
}
