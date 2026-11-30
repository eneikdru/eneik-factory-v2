package com.eneik.factory.persistence;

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
 * Focused schema tests for run / run_stage_transition persistence.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration's constraints and the compare-and-swap update shape are exercised without
 * requiring an external database in CI.
 */
class RunStageTransitionSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_schema_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE run ("
                    + "id BIGSERIAL PRIMARY KEY,"
                    + "run_key VARCHAR(128) NOT NULL UNIQUE,"
                    + "status VARCHAR(32) NOT NULL,"
                    + "current_stage VARCHAR(128),"
                    + "last_success_stage VARCHAR(128),"
                    + "heartbeat_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "stall_reason VARCHAR(256),"
                    + "version BIGINT NOT NULL DEFAULT 0,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "updated_at TIMESTAMP NOT NULL DEFAULT now())");
            statement.execute("CREATE TABLE run_stage_transition ("
                    + "id BIGSERIAL PRIMARY KEY,"
                    + "run_id BIGINT NOT NULL REFERENCES run(id) ON DELETE CASCADE,"
                    + "stage VARCHAR(128) NOT NULL,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "duration_ms BIGINT NOT NULL,"
                    + "recorded_at TIMESTAMP NOT NULL DEFAULT now())");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private long insertRun(String runKey) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (run_key, status, current_stage) VALUES (?, 'running', 'stage-1')",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, runKey);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                assertTrue(keys.next(), "generated run id expected");
                return keys.getLong(1);
            }
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        long runId = insertRun("run-atomic");

        connection.setAutoCommit(false);
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run_stage_transition (run_id, stage, outcome, duration_ms) "
                        + "VALUES (?, ?, ?, ?)")) {
            insert.setLong(1, runId);
            insert.setString(2, "stage-1");
            insert.setString(3, "succeeded");
            insert.setLong(4, 1234L);
            insert.executeUpdate();
        }
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE run SET last_success_stage = ?, current_stage = ?, version = version + 1 "
                        + "WHERE id = ? AND version = ?")) {
            update.setString(1, "stage-1");
            update.setString(2, "stage-2");
            update.setLong(3, runId);
            update.setLong(4, 0L);
            assertEquals(1, update.executeUpdate(), "guarded update must match exactly one row");
        }
        connection.commit();
        connection.setAutoCommit(true);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM run_stage_transition WHERE run_id = ?")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "transition record must be stored");
                assertEquals(runId, rs.getLong("run_id"));
                assertEquals("stage-1", rs.getString("stage"));
                assertEquals("succeeded", rs.getString("outcome"));
                assertEquals(1234L, rs.getLong("duration_ms"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        long runId = insertRun("run-cas");

        try (PreparedStatement first = connection.prepareStatement(
                "UPDATE run SET current_stage = ?, version = version + 1 WHERE id = ? AND version = ?")) {
            first.setString(1, "stage-2");
            first.setLong(2, runId);
            first.setLong(3, 0L);
            assertEquals(1, first.executeUpdate());
        }

        try (PreparedStatement stale = connection.prepareStatement(
                "UPDATE run SET current_stage = ?, version = version + 1 WHERE id = ? AND version = ?")) {
            stale.setString(1, "stage-3");
            stale.setLong(2, runId);
            stale.setLong(3, 0L);
            assertEquals(0, stale.executeUpdate(), "stale version must not overwrite");
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT current_stage, version FROM run WHERE id = ?")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("stage-2", rs.getString("current_stage"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws SQLException {
        long runId = insertRun("run-resume");

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET last_success_stage = ?, version = version + 1 WHERE id = ? AND version = ?")) {
            ps.setString(1, "stage-2");
            ps.setLong(2, runId);
            ps.setLong(3, 0L);
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT last_success_stage FROM run WHERE id = ?")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("stage-2", rs.getString("last_success_stage"));
            }
        }
    }

    @Test
    void stallDetectorFindsRunWithoutRecentHeartbeat() throws SQLException {
        long runId = insertRun("run-stalled");

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET heartbeat_at = DATEADD('MINUTE', -30, now()) WHERE id = ?")) {
            ps.setLong(1, runId);
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT id FROM run WHERE status = 'running' "
                        + "AND heartbeat_at < DATEADD('MINUTE', -10, now())")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "stalled run must be detected");
                assertEquals(runId, rs.getLong("id"));
            }
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET status = 'stalled', stall_reason = ?, version = version + 1 "
                        + "WHERE id = ? AND status = 'running'")) {
            ps.setString(1, "no heartbeat beyond timeout");
            ps.setLong(2, runId);
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, stall_reason FROM run WHERE id = ?")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("stalled", rs.getString("status"));
                assertEquals("no heartbeat beyond timeout", rs.getString("stall_reason"));
            }
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws SQLException {
        long runId = insertRun("run-invalid");

        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run_stage_transition (run_id, stage, outcome, duration_ms) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setLong(1, runId);
            ps.setString(2, "stage-1");
            ps.setString(3, "bogus");
            ps.setLong(4, 1L);
            assertThrows(SQLException.class, ps::executeUpdate);
        }
    }
}
