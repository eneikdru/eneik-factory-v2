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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the run/stage-transition schema: atomic transition
 * write, compare-and-swap on run version, and stall marking.
 */
class RunStageTransitionSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_history;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE orchestration_run ("
                    + "run_id VARCHAR(64) PRIMARY KEY, status VARCHAR(32) NOT NULL, "
                    + "current_stage VARCHAR(64), version BIGINT NOT NULL DEFAULT 0, "
                    + "last_heartbeat TIMESTAMP WITH TIME ZONE, "
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            st.execute("CREATE TABLE stage_transition ("
                    + "transition_id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, stage VARCHAR(64) NOT NULL, "
                    + "outcome VARCHAR(32) NOT NULL, duration_ms BIGINT NOT NULL, "
                    + "sequence_no BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no))");
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status, current_stage, version) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, "run-1");
            ps.setString(2, "RUNNING");
            ps.setString(3, "stage-a");
            ps.setLong(4, 0L);
            ps.executeUpdate();
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void transitionIsStoredWithRunStageOutcomeAndDuration() throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms, sequence_no) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, "run-1");
            ps.setString(2, "stage-a");
            ps.setString(3, "SUCCEEDED");
            ps.setLong(4, 1234L);
            ps.setLong(5, 1L);
            assertEquals(1, ps.executeUpdate());
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("stage-a", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_ms"));
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        int first = casUpdate("run-1", 0L, "stage-b");
        int second = casUpdate("run-1", 0L, "stage-c");
        assertEquals(1, first, "first CAS must win");
        assertEquals(0, second, "stale CAS must be rejected");
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT current_stage, version FROM orchestration_run WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("stage-b", rs.getString("current_stage"));
            assertEquals(1L, rs.getLong("version"));
        }
    }

    @Test
    void stallMarkingRequiresRunningStatus() throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE run_id = ? AND status = ?")) {
            ps.setString(1, "STALLED");
            ps.setString(2, "run-1");
            ps.setString(3, "RUNNING");
            assertEquals(1, ps.executeUpdate());
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ? WHERE run_id = ? AND status = ?")) {
            ps.setString(1, "STALLED");
            ps.setString(2, "run-1");
            ps.setString(3, "RUNNING");
            assertEquals(0, ps.executeUpdate(), "already-stalled run must not transition again");
        }
    }

    @Test
    void duplicateSequenceForSameRunIsRejected() throws SQLException {
        insertTransition(1L);
        assertThrows(SQLException.class, () -> insertTransition(1L));
    }

    private int casUpdate(String runId, long expectedVersion, String nextStage) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1, "
                        + "updated_at = CURRENT_TIMESTAMP WHERE run_id = ? AND version = ?")) {
            ps.setString(1, nextStage);
            ps.setString(2, runId);
            ps.setLong(3, expectedVersion);
            return ps.executeUpdate();
        }
    }

    private void insertTransition(long sequence) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms, sequence_no) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, "run-1");
            ps.setString(2, "stage-a");
            ps.setString(3, "SUCCEEDED");
            ps.setLong(4, 10L);
            ps.setLong(5, sequence);
            ps.executeUpdate();
        }
    }
}
