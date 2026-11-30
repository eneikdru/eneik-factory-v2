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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / stage_transition migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the migration file directly, so the test asserts the real DDL rather
 * than a hand-written copy of it.
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runschema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        String sql = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(MIGRATION)), java.nio.charset.StandardCharsets.UTF_8);
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private void insertRun(String id, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (id, status) VALUES (?, ?)")) {
            ps.setString(1, id);
            ps.setString(2, status);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, durationMs);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1234L);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("BUILD", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_ms"));
        }
    }

    @Test
    void completedStageCannotBeRecordedTwice() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "BUILD", "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "BUILD", "SUCCEEDED", 20L),
                "unique (run_id, stage) must reject a repeated completed stage");
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-3", "RUNNING");

        int first = casStatus("run-3", "RUNNING", "COMPLETED", 0L);
        int second = casStatus("run-3", "RUNNING", "FAILED", 0L);

        assertEquals(1, first, "first CAS from the observed version must win");
        assertEquals(0, second, "stale CAS must not overwrite the committed transition");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT status, version FROM run WHERE id = 'run-3'")) {
            assertTrue(rs.next());
            assertEquals("COMPLETED", rs.getString("status"));
            assertEquals(1L, rs.getLong("version"));
        }
    }

    private int casStatus(String runId, String expectedStatus, String newStatus, long expectedVersion)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET status = ?, version = version + 1 "
                        + "WHERE id = ? AND status = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setString(2, runId);
            ps.setString(3, expectedStatus);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }

    @Test
    void stallDetectorCanFindRunsWithoutRecentHeartbeat() throws Exception {
        insertRun("run-4", "RUNNING");
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("UPDATE run SET heartbeat_at = TIMESTAMP '2020-01-01 00:00:00' "
                    + "WHERE id = 'run-4'");
        }

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT id FROM run WHERE status = 'RUNNING' "
                             + "AND (heartbeat_at IS NULL OR heartbeat_at < CURRENT_TIMESTAMP)")) {
            assertTrue(rs.next(), "a run with a stale heartbeat must be discoverable");
            assertEquals("run-4", rs.getString("id"));
        }
    }
}
