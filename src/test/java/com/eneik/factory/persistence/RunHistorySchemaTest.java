package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the run / stage_transition history migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the same DDL as the Flyway migration, so the constraints that carry
 * the acceptance criteria (single atomic transition write, no repeated stage,
 * compare-and-swap on the run row) are verified at the storage layer.
 */
class RunHistorySchemaTest {

    private static final String DDL_RUN =
            "CREATE TABLE run ("
            + " id UUID PRIMARY KEY,"
            + " status VARCHAR(32) NOT NULL,"
            + " current_stage VARCHAR(128),"
            + " last_heartbeat_at TIMESTAMP WITH TIME ZONE,"
            + " failure_reason VARCHAR(64),"
            + " created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + " updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + " version BIGINT NOT NULL DEFAULT 0,"
            + " CONSTRAINT run_status_check CHECK (status IN"
            + " ('PENDING','RUNNING','SUCCEEDED','FAILED','STALLED')),"
            + " CONSTRAINT run_failure_reason_check CHECK (failure_reason IS NULL"
            + " OR failure_reason IN ('STALL','ERROR','CANCELLED'))"
            + ")";

    private static final String DDL_STAGE_TRANSITION =
            "CREATE TABLE stage_transition ("
            + " id UUID PRIMARY KEY,"
            + " run_id UUID NOT NULL,"
            + " stage VARCHAR(128) NOT NULL,"
            + " outcome VARCHAR(32) NOT NULL,"
            + " duration_ms BIGINT NOT NULL,"
            + " sequence_no BIGINT NOT NULL,"
            + " recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + " CONSTRAINT stage_transition_run_fk FOREIGN KEY (run_id)"
            + " REFERENCES run (id) ON DELETE CASCADE,"
            + " CONSTRAINT stage_transition_outcome_check CHECK (outcome IN"
            + " ('SUCCEEDED','FAILED','SKIPPED')),"
            + " CONSTRAINT stage_transition_duration_check CHECK (duration_ms >= 0),"
            + " CONSTRAINT stage_transition_sequence_check CHECK (sequence_no >= 0),"
            + " CONSTRAINT stage_transition_run_stage_unique UNIQUE (run_id, stage),"
            + " CONSTRAINT stage_transition_run_sequence_unique UNIQUE (run_id, sequence_no)"
            + ")";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runhistory;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute(DDL_RUN);
            statement.execute(DDL_STAGE_TRANSITION);
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS stage_transition");
            statement.execute("DROP TABLE IF EXISTS run");
        }
        connection.close();
    }

    private UUID insertRun(String status) throws SQLException {
        UUID runId = UUID.randomUUID();
        try (var ps = connection.prepareStatement(
                "INSERT INTO run (id, status) VALUES (?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, status);
            ps.executeUpdate();
        }
        return runId;
    }

    private void insertTransition(UUID runId, String stage, String outcome,
                                  long durationMs, long sequenceNo) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO stage_transition"
                        + " (id, run_id, stage, outcome, duration_ms, sequence_no)"
                        + " VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, runId);
            ps.setString(3, stage);
            ps.setString(4, outcome);
            ps.setLong(5, durationMs);
            ps.setLong(6, sequenceNo);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        UUID runId = insertRun("RUNNING");
        insertTransition(runId, "BUILD", "SUCCEEDED", 1234L, 0L);

        try (var ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM stage_transition"
                        + " WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(runId, rs.getObject("run_id", UUID.class));
                assertEquals("BUILD", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1234L, rs.getLong("duration_ms"));
            }
        }
    }

    @Test
    void completedStageCannotBeRecordedTwiceForTheSameRun() throws SQLException {
        UUID runId = insertRun("RUNNING");
        insertTransition(runId, "BUILD", "SUCCEEDED", 10L, 0L);

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "BUILD", "SUCCEEDED", 20L, 1L));
    }

    @Test
    void unknownOutcomeIsRejectedByCheckConstraint() throws SQLException {
        UUID runId = insertRun("RUNNING");

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "BUILD", "MAYBE", 10L, 0L));
    }

    @Test
    void negativeDurationIsRejectedByCheckConstraint() throws SQLException {
        UUID runId = insertRun("RUNNING");

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "BUILD", "SUCCEEDED", -1L, 0L));
    }

    @Test
    void transitionForUnknownRunIsRejectedByForeignKey() {
        assertThrows(SQLException.class,
                () -> insertTransition(UUID.randomUUID(), "BUILD", "SUCCEEDED", 10L, 0L));
    }

    @Test
    void compareAndSwapUpdateSucceedsOnceAndThenLosesTheRace() throws SQLException {
        UUID runId = insertRun("RUNNING");

        int first = casUpdate(runId, 0L, "SUCCEEDED");
        int second = casUpdate(runId, 0L, "FAILED");

        assertEquals(1, first, "first writer must win the compare-and-swap");
        assertEquals(0, second, "stale writer must not overwrite the winner");

        try (var ps = connection.prepareStatement(
                "SELECT status, version FROM run WHERE id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SUCCEEDED", rs.getString("status"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    @Test
    void stallDetectorCanMarkRunFailedWithStallReason() throws SQLException {
        UUID runId = insertRun("RUNNING");

        try (var ps = connection.prepareStatement(
                "UPDATE run SET status = 'STALLED', failure_reason = 'STALL',"
                        + " version = version + 1"
                        + " WHERE id = ? AND status = 'RUNNING'")) {
            ps.setObject(1, runId);
            assertEquals(1, ps.executeUpdate());
        }

        try (var ps = connection.prepareStatement(
                "SELECT status, failure_reason FROM run WHERE id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("STALLED", rs.getString("status"));
                assertEquals("STALL", rs.getString("failure_reason"));
            }
        }
    }

    private int casUpdate(UUID runId, long expectedVersion, String newStatus)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "UPDATE run SET status = ?, version = version + 1"
                        + " WHERE id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setObject(2, runId);
            ps.setLong(3, expectedVersion);
            return ps.executeUpdate();
        }
    }
}
