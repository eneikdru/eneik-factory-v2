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
 * <p>Verifies the invariants the JTBD depends on:
 * <ul>
 *   <li>a stage completion is a single atomic INSERT of one transition row;</li>
 *   <li>a completed stage cannot be repeated for the same run/attempt (unique key);</li>
 *   <li>compare-and-swap on orchestration_run.version prevents a lost update;</li>
 *   <li>a run past its heartbeat timeout is selectable for stall detection.</li>
 * </ul>
 */
class RunTransitionHistorySchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:runhistory;DB_CLOSE_DELAY=-1", "sa", "");
        connection.setAutoCommit(true);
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
    void stageCompletionIsStoredAsSingleTransitionRow() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING", 0L);

        insertTransition(runId, "BUILD", "SUCCEEDED", 1234L, 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "expected exactly one transition row");
                assertEquals("BUILD", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1234L, rs.getLong("duration_millis"));
                assertTrue(!rs.next(), "expected exactly one transition row");
            }
        }
    }

    @Test
    void completedStageCannotBeRepeatedForSameAttempt() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING", 0L);
        insertTransition(runId, "BUILD", "SUCCEEDED", 10L, 1);

        assertThrows(SQLException.class, () -> insertTransition(runId, "BUILD", "SUCCEEDED", 20L, 1));
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING", 0L);

        int first = casStatus(runId, 0L, "COMPLETED");
        int second = casStatus(runId, 0L, "FAILED");

        assertEquals(1, first, "first CAS must win");
        assertEquals(0, second, "stale CAS must not overwrite");
        assertEquals("COMPLETED", readStatus(runId));
    }

    @Test
    void stalledRunIsSelectableByHeartbeatTimeout() throws Exception {
        UUID staleRun = UUID.randomUUID();
        UUID freshRun = UUID.randomUUID();
        insertRunWithHeartbeat(staleRun, "RUNNING", 0L, "2000-01-01 00:00:00+00");
        insertRunWithHeartbeat(freshRun, "RUNNING", 0L, "2999-01-01 00:00:00+00");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id FROM orchestration_run "
                        + "WHERE status = 'RUNNING' AND last_heartbeat_at < ?")) {
            ps.setString(1, "2100-01-01 00:00:00+00");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "expected the stale run to be selected");
                assertEquals(staleRun, rs.getObject("run_id", UUID.class));
                assertTrue(!rs.next(), "expected only the stale run to be selected");
            }
        }
    }

    private void insertRun(UUID runId, String status, long version) throws SQLException {
        insertRunWithHeartbeat(runId, status, version, "2026-01-01 00:00:00+00");
    }

    private void insertRunWithHeartbeat(UUID runId, String status, long version, String heartbeat)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status, version, last_heartbeat_at) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, status);
            ps.setLong(3, version);
            ps.setString(4, heartbeat);
            ps.executeUpdate();
        }
    }

    private void insertTransition(UUID runId, String stage, String outcome, long duration, int attempt)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_millis, attempt) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, duration);
            ps.setInt(5, attempt);
            ps.executeUpdate();
        }
    }

    private int casStatus(UUID runId, long expectedVersion, String newStatus) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setObject(2, runId);
            ps.setLong(3, expectedVersion);
            return ps.executeUpdate();
        }
    }

    private String readStatus(UUID runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status FROM orchestration_run WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getString("status");
            }
        }
    }
}
