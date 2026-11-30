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
 * Focused contract test for the run / stage-transition migration.
 * Verifies the schema supports atomic transition writes, no repeated completed
 * stage, stall marking, and compare-and-swap on the run row.
 */
class RunStageTransitionSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:runhist;DB_CLOSE_DELAY=-1", "sa", "");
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
        insertTransition("run-1", "stage-a", 1, "SUCCEEDED", 120L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT outcome, duration_millis FROM stage_transition WHERE run_id = ? AND stage = ?")) {
            ps.setString(1, "run-1");
            ps.setString(2, "stage-a");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(120L, rs.getLong("duration_millis"));
            }
        }
    }

    @Test
    void completedStageCannotBeRecordedTwice() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "stage-a", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "stage-a", 1, "SUCCEEDED", 10L));
    }

    @Test
    void stallMarkingPersistsReason() throws Exception {
        insertRun("run-3", "RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, stall_reason = ? WHERE run_id = ? AND status = ?")) {
            ps.setString(1, "FAILED");
            ps.setString(2, "heartbeat timeout");
            ps.setString(3, "run-3");
            ps.setString(4, "RUNNING");
            assertEquals(1, ps.executeUpdate());
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-3");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("FAILED", rs.getString("status"));
                assertEquals("heartbeat timeout", rs.getString("stall_reason"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-4", "RUNNING");
        assertEquals(1, casUpdate("run-4", 0L, "stage-b"));
        assertEquals(0, casUpdate("run-4", 0L, "stage-c"));
    }

    private int casUpdate(String runId, long expectedVersion, String stage) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, stage);
            ps.setString(2, runId);
            ps.setLong(3, expectedVersion);
            return ps.executeUpdate();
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

    private void insertTransition(String runId, String stage, int attempt, String outcome, long duration)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, duration);
            ps.executeUpdate();
        }
    }
}
