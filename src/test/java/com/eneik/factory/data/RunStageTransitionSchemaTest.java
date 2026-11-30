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
 * Focused schema test for the run and stage-transition history tables.
 *
 * <p>Verifies the acceptance criteria that can be checked at the storage layer:
 * a transition is written atomically with run id, stage, outcome and duration;
 * a duplicate (run, stage, attempt) write is rejected so a completed stage is
 * never recorded twice; and the optimistic version column supports
 * compare-and-swap so concurrent writers cannot lose an update.
 */
class RunStageTransitionSchemaTest {

    private static final String RUN_ID = "run-0001";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:runhist;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE orchestration_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY, "
                    + "status VARCHAR(32) NOT NULL, "
                    + "current_stage VARCHAR(128), "
                    + "last_success_stage VARCHAR(128), "
                    + "stall_reason VARCHAR(256), "
                    + "version BIGINT NOT NULL DEFAULT 0, "
                    + "started_at TIMESTAMP NOT NULL, "
                    + "updated_at TIMESTAMP NOT NULL, "
                    + "last_heartbeat_at TIMESTAMP)");
            st.execute("CREATE TABLE stage_transition ("
                    + "transition_id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "stage VARCHAR(128) NOT NULL, "
                    + "attempt INTEGER NOT NULL DEFAULT 1, "
                    + "outcome VARCHAR(32) NOT NULL, "
                    + "duration_ms BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP NOT NULL, "
                    + "CONSTRAINT uq_stage_transition_run_stage_attempt "
                    + "UNIQUE (run_id, stage, attempt))");
        }
        insertRun();
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void transitionIsStoredWithRunStageOutcomeAndDuration() throws SQLException {
        recordTransition("build", 1, "SUCCEEDED", 1234L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "expected one transition row");
                assertEquals(RUN_ID, rs.getString("run_id"));
                assertEquals("build", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1234L, rs.getLong("duration_ms"));
            }
        }
    }

    @Test
    void completedStageCannotBeRecordedTwice() throws SQLException {
        recordTransition("build", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class,
                () -> recordTransition("build", 1, "SUCCEEDED", 10L),
                "duplicate (run, stage, attempt) must be rejected");
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        long observed = readVersion();
        assertEquals(1, casUpdate(observed, "RUNNING", "build"),
                "first CAS with the observed version must succeed");
        assertEquals(0, casUpdate(observed, "FAILED", "build"),
                "stale CAS with the same version must not overwrite");
        assertEquals(2L, readVersion());
    }

    private void insertRun() throws SQLException {
        Timestamp now = Timestamp.from(Instant.parse("2026-11-29T00:00:00Z"));
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run "
                        + "(run_id, status, version, started_at, updated_at, last_heartbeat_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, RUN_ID);
            ps.setString(2, "PENDING");
            ps.setLong(3, 1L);
            ps.setTimestamp(4, now);
            ps.setTimestamp(5, now);
            ps.setTimestamp(6, now);
            ps.executeUpdate();
        }
    }

    private void recordTransition(String stage, int attempt, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, attempt, outcome, duration_ms, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, RUN_ID);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, durationMs);
            ps.setTimestamp(6, Timestamp.from(Instant.parse("2026-11-29T00:00:01Z")));
            ps.executeUpdate();
        }
    }

    private long readVersion() throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT version FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, RUN_ID);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getLong("version");
            }
        }
    }

    private int casUpdate(long expectedVersion, String newStatus, String currentStage)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run "
                        + "SET status = ?, current_stage = ?, version = version + 1, updated_at = ? "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setString(2, currentStage);
            ps.setTimestamp(3, Timestamp.from(Instant.parse("2026-11-29T00:00:02Z")));
            ps.setString(4, RUN_ID);
            ps.setLong(5, expectedVersion);
            return ps.executeUpdate();
        }
    }
}
