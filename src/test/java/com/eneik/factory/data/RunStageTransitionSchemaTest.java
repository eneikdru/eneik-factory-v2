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
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the run and stage-transition history migration.
 * Uses an in-memory H2 database in MySQL compatibility mode so the migration
 * file itself is exercised, not a hand-written copy of it.
 */
class RunStageTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/"
                    + "V20261129223431345__create_run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runhistory;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM '" + MIGRATION + "'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "build", 1, "SUCCEEDED", 1200L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT run_id, stage, outcome, duration_millis FROM stage_transition")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("build", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1200L, rs.getLong("duration_millis"));
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "build", 1, "SUCCEEDED", 100L);
        insertTransition("run-2", "test", 1, "SUCCEEDED", 200L);
        insertTransition("run-2", "deploy", 1, "FAILED", 300L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY recorded_at DESC, transition_id DESC LIMIT 1")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("test", rs.getString("stage"));
            }
        }
    }

    @Test
    void stallDetectionFindsRunWithoutRecentHeartbeat() throws Exception {
        insertRun("run-3", "RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET heartbeat_at = ? WHERE run_id = ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            ps.setString(2, "run-3");
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id FROM orchestration_run WHERE status = 'RUNNING' "
                        + "AND (heartbeat_at IS NULL OR heartbeat_at < ?)")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-01-01T01:00:00Z")));
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("run-3", rs.getString("run_id"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-4", "RUNNING");

        int first = casStatus("run-4", "RUNNING", "COMPLETED", 0L);
        int second = casStatus("run-4", "RUNNING", "FAILED", 0L);

        assertEquals(1, first);
        assertEquals(0, second);
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, version FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-4");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("COMPLETED", rs.getString("status"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejected() throws Exception {
        insertRun("run-5", "RUNNING");
        insertTransition("run-5", "build", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class,
                () -> insertTransition("run-5", "build", 1, "SUCCEEDED", 10L));
    }

    @Test
    void transitionRequiresExistingRun() {
        assertThrows(SQLException.class,
                () -> insertTransition("missing-run", "build", 1, "SUCCEEDED", 10L));
    }

    private int casStatus(String runId, String expected, String next, long expectedVersion)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1, updated_at = ? "
                        + "WHERE run_id = ? AND status = ? AND version = ?")) {
            ps.setString(1, next);
            ps.setTimestamp(2, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            ps.setString(3, runId);
            ps.setString(4, expected);
            ps.setLong(5, expectedVersion);
            return ps.executeUpdate();
        }
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run "
                        + "(run_id, status, version, started_at, updated_at) VALUES (?, ?, 0, ?, ?)")) {
            Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setTimestamp(3, now);
            ps.setTimestamp(4, now);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, int attempt, String outcome,
                                  long durationMillis) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, attempt, outcome, duration_millis, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, durationMillis);
            ps.setTimestamp(6, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            ps.executeUpdate();
        }
    }
}
