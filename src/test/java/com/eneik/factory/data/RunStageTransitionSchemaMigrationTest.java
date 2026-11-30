package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run and stage-transition history schema: atomic transition
 * recording, resume from the last successful stage, stall detection, and
 * compare-and-swap protection against lost updates.
 */
class RunStageTransitionSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:run_transition;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        applyMigration();
    }

    private void applyMigration() throws SQLException, IOException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String part : sql.split(";")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            if (in == null) {
                throw new IOException("Migration not found on classpath: " + MIGRATION);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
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

    private void recordTransition(String runId, String stage, int attempt, String outcome, long duration)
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

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING");
        recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 1234L);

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
    void resumeReadsLastSuccessfulStage() throws SQLException {
        insertRun("run-2", "RUNNING");
        recordTransition("run-2", "BUILD", 1, "SUCCEEDED", 100L);
        recordTransition("run-2", "TEST", 1, "SUCCEEDED", 200L);
        recordTransition("run-2", "DEPLOY", 1, "FAILED", 50L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY recorded_at DESC, transition_id DESC LIMIT 1")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("TEST", rs.getString("stage"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejected() throws SQLException {
        insertRun("run-3", "RUNNING");
        recordTransition("run-3", "BUILD", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class,
                () -> recordTransition("run-3", "BUILD", 1, "SUCCEEDED", 10L));
    }

    @Test
    void invalidOutcomeIsRejected() throws SQLException {
        insertRun("run-4", "RUNNING");
        assertThrows(SQLException.class,
                () -> recordTransition("run-4", "BUILD", 1, "BOGUS", 10L));
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-5", "RUNNING");

        int first = casUpdate("run-5", "RUNNING", "SUCCEEDED", 0L);
        assertEquals(1, first);

        int second = casUpdate("run-5", "RUNNING", "FAILED", 0L);
        assertEquals(0, second);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-5");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SUCCEEDED", rs.getString("status"));
            }
        }
    }

    private int casUpdate(String runId, String expectedStatus, String newStatus, long expectedVersion)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setString(2, runId);
            ps.setString(3, expectedStatus);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }

    @Test
    void stallDetectionMarksRunFailedWithReason() throws SQLException {
        insertRun("run-6", "RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'STALLED', stall_reason = ? "
                        + "WHERE run_id = ? AND status = 'RUNNING'")) {
            ps.setString(1, "no heartbeat beyond timeout");
            ps.setString(2, "run-6");
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-6");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("STALLED", rs.getString("status"));
                assertEquals("no heartbeat beyond timeout", rs.getString("stall_reason"));
            }
        }
    }
}
