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
 * Focused schema test for the run and stage-transition history slice.
 *
 * <p>Verifies the four acceptance-criteria shapes against a real in-memory database:
 * atomic transition write, resume from last successful stage, stall detection query,
 * and compare-and-swap protection against lost updates.
 */
class RunStageTransitionSchemaTest {

    private static final String SCHEMA_RESOURCE =
            "db/migration/V20261129223431345__create_run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        applySchema(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private static void applySchema(Connection connection) throws Exception {
        String sql = new String(
                RunStageTransitionSchemaTest.class.getClassLoader()
                        .getResourceAsStream(SCHEMA_RESOURCE)
                        .readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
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

    private void insertTransition(String runId, String stage, String outcome, long duration, int sequence)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_millis, sequence_no) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, duration);
            ps.setInt(5, sequence);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1234L, 0);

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
    void resumeReadsLastSuccessfulStage() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "BUILD", "SUCCEEDED", 100L, 0);
        insertTransition("run-2", "TEST", "SUCCEEDED", 200L, 1);
        insertTransition("run-2", "DEPLOY", "FAILED", 50L, 2);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY sequence_no DESC LIMIT 1")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("TEST", rs.getString("stage"));
            }
        }
    }

    @Test
    void stallDetectorFindsRunWithoutRecentHeartbeat() throws Exception {
        insertRun("run-3", "RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET heartbeat_at = CURRENT_TIMESTAMP - INTERVAL '1' HOUR "
                        + "WHERE run_id = ?")) {
            ps.setString(1, "run-3");
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id FROM orchestration_run WHERE status = 'RUNNING' "
                        + "AND (heartbeat_at IS NULL OR heartbeat_at < CURRENT_TIMESTAMP - INTERVAL '30' MINUTE)")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("run-3", rs.getString("run_id"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-4", "RUNNING");

        int first = casUpdate("run-4", 0L, "COMPLETED");
        assertEquals(1, first);

        int stale = casUpdate("run-4", 0L, "FAILED");
        assertEquals(0, stale);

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

    private int casUpdate(String runId, long expectedVersion, String newStatus) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setString(2, runId);
            ps.setLong(3, expectedVersion);
            return ps.executeUpdate();
        }
    }

    @Test
    void duplicateSequenceForSameRunIsRejected() throws Exception {
        insertRun("run-5", "RUNNING");
        insertTransition("run-5", "BUILD", "SUCCEEDED", 10L, 0);
        assertThrows(SQLException.class, () -> insertTransition("run-5", "TEST", "SUCCEEDED", 10L, 0));
    }

    @Test
    void invalidOutcomeIsRejected() throws Exception {
        insertRun("run-6", "RUNNING");
        assertThrows(SQLException.class, () -> insertTransition("run-6", "BUILD", "MAYBE", 10L, 0));
    }
}
