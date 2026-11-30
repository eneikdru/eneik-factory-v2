package com.eneik.factory.data;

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
 * Focused schema test for the run and stage-transition history migration.
 *
 * <p>Uses an in-memory H2 database in PostgreSQL compatibility mode and applies
 * the migration file directly, so the test exercises the real DDL rather than a
 * hand-written copy of it.
 */
class RunStageTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/"
                    + "V20261129223431345__create_run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_history_" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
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
        String sql = new String(
                java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statement.execute(trimmed);
            }
        }
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status) VALUES (?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long duration)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_millis) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, duration);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1234L);

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT run_id, stage, outcome, duration_millis FROM stage_transition")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("BUILD", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_millis"));
        }
    }

    @Test
    void completedStageCannotBeRecordedTwice() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "TEST", "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "TEST", "SUCCEEDED", 20L));
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws Exception {
        insertRun("run-3", "RUNNING");
        insertTransition("run-3", "BUILD", "SUCCEEDED", 5L);
        insertTransition("run-3", "TEST", "SUCCEEDED", 6L);
        insertTransition("run-3", "DEPLOY", "FAILED", 7L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY recorded_at DESC, transition_id DESC LIMIT 1")) {
            ps.setString(1, "run-3");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("TEST", rs.getString("stage"));
            }
        }
    }

    @Test
    void stallDetectorCanFindRunWithoutRecentHeartbeat() throws Exception {
        insertRun("run-4", "RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'STALLED', failure_reason = 'stall' "
                        + "WHERE run_id = ? AND status = 'RUNNING'")) {
            ps.setString(1, "run-4");
            assertEquals(1, ps.executeUpdate());
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, failure_reason FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-4");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("STALLED", rs.getString("status"));
                assertEquals("stall", rs.getString("failure_reason"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-5", "RUNNING");

        // First writer wins with the expected version.
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'COMPLETED', version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, "run-5");
            ps.setLong(2, 0L);
            assertEquals(1, ps.executeUpdate());
        }

        // Second writer with the stale version must not update anything.
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'FAILED', version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, "run-5");
            ps.setLong(2, 0L);
            assertEquals(0, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, version FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-5");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("COMPLETED", rs.getString("status"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }
}
