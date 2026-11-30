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
 * Verifies the run / stage-transition persistence schema: atomic transition
 * write, resume from last successful stage, stall detection and
 * compare-and-swap protection against lost updates.
 */
class RunStageTransitionSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/"
                    + "V20261129223431345__create_run_and_stage_transition.sql'");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING");

        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, attempt, outcome, duration_millis) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            insert.setString(1, "run-1");
            insert.setString(2, "build");
            insert.setInt(3, 1);
            insert.setString(4, "SUCCEEDED");
            insert.setLong(5, 1234L);
            assertEquals(1, insert.executeUpdate());
        }

        try (Statement select = connection.createStatement();
             ResultSet rs = select.executeQuery(
                     "SELECT run_id, stage, outcome, duration_millis "
                             + "FROM stage_transition WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("build", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_millis"));
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws SQLException {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "prepare", "SUCCEEDED", 10L);
        insertTransition("run-2", "build", "SUCCEEDED", 20L);
        insertTransition("run-2", "test", "FAILED", 30L);

        try (Statement select = connection.createStatement();
             ResultSet rs = select.executeQuery(
                     "SELECT stage FROM stage_transition "
                             + "WHERE run_id = 'run-2' AND outcome = 'SUCCEEDED' "
                             + "ORDER BY transition_id DESC LIMIT 1")) {
            assertTrue(rs.next());
            assertEquals("build", rs.getString("stage"));
        }
    }

    @Test
    void stallDetectionFindsRunWithoutRecentHeartbeat() throws SQLException {
        insertRun("run-3", "RUNNING");
        try (Statement update = connection.createStatement()) {
            update.executeUpdate(
                    "UPDATE orchestration_run SET last_heartbeat_at = "
                            + "TIMESTAMPADD(MINUTE, -60, CURRENT_TIMESTAMP) "
                            + "WHERE run_id = 'run-3'");
        }

        try (Statement select = connection.createStatement();
             ResultSet rs = select.executeQuery(
                     "SELECT run_id FROM orchestration_run "
                             + "WHERE status = 'RUNNING' AND last_heartbeat_at < "
                             + "TIMESTAMPADD(MINUTE, -30, CURRENT_TIMESTAMP)")) {
            assertTrue(rs.next());
            assertEquals("run-3", rs.getString("run_id"));
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-4", "RUNNING");

        int first = casUpdate("run-4", "RUNNING", "COMPLETED");
        int second = casUpdate("run-4", "RUNNING", "FAILED");

        assertEquals(1, first);
        assertEquals(0, second);

        try (Statement select = connection.createStatement();
             ResultSet rs = select.executeQuery(
                     "SELECT status FROM orchestration_run WHERE run_id = 'run-4'")) {
            assertTrue(rs.next());
            assertEquals("COMPLETED", rs.getString("status"));
        }
    }

    @Test
    void transitionRequiresExistingRun() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertTransition("missing-run", "build", "SUCCEEDED", 5L));
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status) VALUES (?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, status);
            insert.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long duration)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, attempt, outcome, duration_millis) "
                        + "VALUES (?, ?, 1, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setString(3, outcome);
            insert.setLong(4, duration);
            insert.executeUpdate();
        }
    }

    private int casUpdate(String runId, String expectedStatus, String newStatus)
            throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, "
                        + "updated_at = CURRENT_TIMESTAMP, version = version + 1 "
                        + "WHERE run_id = ? AND status = ?")) {
            update.setString(1, newStatus);
            update.setString(2, runId);
            update.setString(3, expectedStatus);
            return update.executeUpdate();
        }
    }
}
