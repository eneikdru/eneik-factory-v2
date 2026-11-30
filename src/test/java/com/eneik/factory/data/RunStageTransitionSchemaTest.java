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
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema tests for the run and stage-transition history migration.
 * Uses an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration SQL is exercised as written.
 */
class RunStageTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_history;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)));
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty()) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status, current_stage, last_heartbeat) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setString(3, "STAGE_A");
            ps.setTimestamp(4, Timestamp.from(Instant.now()));
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, int attempt, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_ms) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, durationMs);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "STAGE_A", 1, "SUCCEEDED", 1234L);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM stage_transition WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("STAGE_A", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_ms"));
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "STAGE_A", 1, "SUCCEEDED", 10L);
        insertTransition("run-2", "STAGE_B", 1, "FAILED", 20L);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT stage FROM stage_transition WHERE run_id = 'run-2' AND outcome = 'SUCCEEDED' "
                             + "ORDER BY recorded_at DESC, transition_id DESC LIMIT 1")) {
            assertTrue(rs.next());
            assertEquals("STAGE_A", rs.getString("stage"));
        }
    }

    @Test
    void stallDetectorFindsRunsWithoutRecentHeartbeat() throws Exception {
        insertRun("run-3", "RUNNING");
        Instant stale = Instant.now().minus(2, ChronoUnit.HOURS);
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET last_heartbeat = ? WHERE run_id = ?")) {
            ps.setTimestamp(1, Timestamp.from(stale));
            ps.setString(2, "run-3");
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id FROM orchestration_run WHERE status = 'RUNNING' AND last_heartbeat < ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)));
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("run-3", rs.getString("run_id"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-4", "RUNNING");

        int first = casStatus("run-4", "RUNNING", "SUCCEEDED");
        int second = casStatus("run-4", "RUNNING", "FAILED");

        assertEquals(1, first, "first CAS from RUNNING must win");
        assertEquals(0, second, "second CAS must not resurrect a terminal run");

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT status FROM orchestration_run WHERE run_id = 'run-4'")) {
            assertTrue(rs.next());
            assertEquals("SUCCEEDED", rs.getString("status"));
        }
    }

    @Test
    void duplicateTransitionForSameAttemptIsRejected() throws Exception {
        insertRun("run-5", "RUNNING");
        insertTransition("run-5", "STAGE_A", 1, "SUCCEEDED", 5L);
        assertThrows(SQLException.class,
                () -> insertTransition("run-5", "STAGE_A", 1, "SUCCEEDED", 5L));
    }

    private int casStatus(String runId, String expected, String next) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE run_id = ? AND status = ?")) {
            ps.setString(1, next);
            ps.setString(2, runId);
            ps.setString(3, expected);
            return ps.executeUpdate();
        }
    }
}
