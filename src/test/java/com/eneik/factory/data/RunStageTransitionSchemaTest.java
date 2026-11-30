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
 * Focused schema verification for the run and stage-transition history.
 *
 * <p>Runs the shipped migration against an in-memory H2 database and asserts the
 * four invariants of the slice: atomic transition write, resume from the last
 * successful stage, stall marking, and compare-and-swap lost-update prevention.
 */
class RunStageTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/"
                    + "V20261129223431345__create_run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:runhistory;DB_CLOSE_DELAY=-1");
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
    void transitionRecordIsStoredWithRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING", null, Instant.parse("2026-11-29T22:00:00Z"));

        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, outcome, duration_ms, attempt, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            insert.setString(1, "run-1");
            insert.setString(2, "INGEST");
            insert.setString(3, "SUCCEEDED");
            insert.setLong(4, 1234L);
            insert.setInt(5, 1);
            insert.setTimestamp(6, Timestamp.from(Instant.parse("2026-11-29T22:00:05Z")));
            insert.executeUpdate();
        }

        try (Statement query = connection.createStatement();
                ResultSet rows = query.executeQuery(
                        "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            assertTrue(rows.next(), "transition row must exist");
            assertEquals("run-1", rows.getString("run_id"));
            assertEquals("INGEST", rows.getString("stage"));
            assertEquals("SUCCEEDED", rows.getString("outcome"));
            assertEquals(1234L, rows.getLong("duration_ms"));
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws Exception {
        insertRun("run-2", "RUNNING", null, Instant.parse("2026-11-29T22:00:00Z"));
        appendTransition("run-2", "INGEST", "SUCCEEDED", 10L, 1, "2026-11-29T22:00:01Z");
        appendTransition("run-2", "PLAN", "SUCCEEDED", 20L, 1, "2026-11-29T22:00:02Z");
        appendTransition("run-2", "EXECUTE", "FAILED", 30L, 1, "2026-11-29T22:00:03Z");

        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET last_successful_stage = ("
                        + "SELECT stage FROM stage_transition "
                        + "WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY recorded_at DESC LIMIT 1) WHERE run_id = ?")) {
            update.setString(1, "run-2");
            update.setString(2, "run-2");
            update.executeUpdate();
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT last_successful_stage FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, "run-2");
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertEquals("PLAN", rows.getString("last_successful_stage"));
            }
        }
    }

    @Test
    void stallDetectorMarksRunFailedWithStallReason() throws Exception {
        insertRun("run-3", "RUNNING", null, Instant.parse("2026-11-29T20:00:00Z"));

        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'FAILED', stall_reason = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = 'RUNNING' AND heartbeat_at < ?")) {
            update.setString(1, "no heartbeat beyond timeout");
            update.setString(2, "run-3");
            update.setTimestamp(3, Timestamp.from(Instant.parse("2026-11-29T21:00:00Z")));
            assertEquals(1, update.executeUpdate(), "stall update must affect exactly one row");
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, "run-3");
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertEquals("FAILED", rows.getString("status"));
                assertEquals("no heartbeat beyond timeout", rows.getString("stall_reason"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-4", "RUNNING", null, Instant.parse("2026-11-29T22:00:00Z"));

        long observedVersion = readVersion("run-4");

        try (PreparedStatement first = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'COMPLETED', version = version + 1 "
                        + "WHERE run_id = ? AND status = 'RUNNING' AND version = ?")) {
            first.setString(1, "run-4");
            first.setLong(2, observedVersion);
            assertEquals(1, first.executeUpdate());
        }

        try (PreparedStatement second = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'FAILED', version = version + 1 "
                        + "WHERE run_id = ? AND status = 'RUNNING' AND version = ?")) {
            second.setString(1, "run-4");
            second.setLong(2, observedVersion);
            assertEquals(0, second.executeUpdate(), "stale writer must not overwrite");
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, "run-4");
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertEquals("COMPLETED", rows.getString("status"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejected() throws Exception {
        insertRun("run-5", "RUNNING", null, Instant.parse("2026-11-29T22:00:00Z"));
        appendTransition("run-5", "INGEST", "SUCCEEDED", 10L, 1, "2026-11-29T22:00:01Z");

        assertThrows(SQLException.class,
                () -> appendTransition("run-5", "INGEST", "SUCCEEDED", 10L, 1,
                        "2026-11-29T22:00:02Z"));
    }

    private void insertRun(String runId, String status, String lastStage, Instant heartbeat)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run "
                        + "(run_id, status, last_successful_stage, heartbeat_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            Timestamp now = Timestamp.from(heartbeat);
            insert.setString(1, runId);
            insert.setString(2, status);
            insert.setString(3, lastStage);
            insert.setTimestamp(4, now);
            insert.setTimestamp(5, now);
            insert.setTimestamp(6, now);
            insert.executeUpdate();
        }
    }

    private void appendTransition(String runId, String stage, String outcome, long durationMs,
            int attempt, String recordedAt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, outcome, duration_ms, attempt, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setString(3, outcome);
            insert.setLong(4, durationMs);
            insert.setInt(5, attempt);
            insert.setTimestamp(6, Timestamp.from(Instant.parse(recordedAt)));
            insert.executeUpdate();
        }
    }

    private long readVersion(String runId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT version FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, runId);
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next());
                return rows.getLong("version");
            }
        }
    }
}
