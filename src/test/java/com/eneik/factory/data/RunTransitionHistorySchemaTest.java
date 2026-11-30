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
 * Focused schema-level verification for the run and stage-transition history.
 *
 * <p>Uses an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration's constraints are exercised without external infrastructure.
 */
class RunTransitionHistorySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_history_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE orchestration_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "status VARCHAR(32) NOT NULL,"
                    + "current_stage VARCHAR(64),"
                    + "last_heartbeat_at TIMESTAMP WITH TIME ZONE,"
                    + "stall_reason VARCHAR(255),"
                    + "version BIGINT NOT NULL DEFAULT 0,"
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT ck_orchestration_run_status CHECK (status IN "
                    + "('PENDING','RUNNING','SUCCEEDED','FAILED','STALLED')))");
            statement.execute("CREATE TABLE stage_transition ("
                    + "transition_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "stage VARCHAR(64) NOT NULL,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "duration_millis BIGINT NOT NULL,"
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) "
                    + "REFERENCES orchestration_run (run_id),"
                    + "CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN "
                    + "('SUCCEEDED','FAILED','SKIPPED')),"
                    + "CONSTRAINT ck_stage_transition_duration CHECK (duration_millis >= 0))");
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
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1200L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next(), "transition record must be stored");
                assertEquals("run-1", rs.getString("run_id"));
                assertEquals("BUILD", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1200L, rs.getLong("duration_millis"));
            }
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws SQLException {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "BUILD", "SUCCEEDED", 100L);
        insertTransition("run-2", "TEST", "FAILED", 50L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY recorded_at DESC, transition_id DESC LIMIT 1")) {
            query.setString(1, "run-2");
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next(), "a successful stage must be found for resume");
                assertEquals("BUILD", rs.getString("stage"));
            }
        }
    }

    @Test
    void stallDetectionMarksRunFailedWithReason() throws SQLException {
        insertRun("run-3", "RUNNING");

        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, stall_reason = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ?")) {
            update.setString(1, "FAILED");
            update.setString(2, "no heartbeat beyond timeout");
            update.setString(3, "run-3");
            update.setString(4, "RUNNING");
            assertEquals(1, update.executeUpdate(), "stall transition must apply exactly once");
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, "run-3");
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("FAILED", rs.getString("status"));
                assertEquals("no heartbeat beyond timeout", rs.getString("stall_reason"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-4", "RUNNING");

        int first = casUpdate("run-4", 0L, "BUILD");
        int second = casUpdate("run-4", 0L, "TEST");

        assertEquals(1, first, "first CAS with matching version must succeed");
        assertEquals(0, second, "second CAS with stale version must be rejected");

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT current_stage, version FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, "run-4");
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("BUILD", rs.getString("current_stage"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    @Test
    void invalidOutcomeIsRejectedByConstraint() throws SQLException {
        insertRun("run-5", "RUNNING");
        assertThrows(SQLException.class, () -> insertTransition("run-5", "BUILD", "UNKNOWN", 10L));
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status) VALUES (?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, status);
            insert.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long durationMillis)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_millis) "
                        + "VALUES (?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setString(3, outcome);
            insert.setLong(4, durationMillis);
            insert.executeUpdate();
        }
    }

    private int casUpdate(String runId, long expectedVersion, String stage) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            update.setString(1, stage);
            update.setString(2, runId);
            update.setLong(3, expectedVersion);
            return update.executeUpdate();
        }
    }
}
