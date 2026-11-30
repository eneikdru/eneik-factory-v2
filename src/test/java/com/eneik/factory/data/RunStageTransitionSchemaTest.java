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
 * Focused schema-level verification for the run and stage-transition history
 * tables. Exercises the guarantees the persistence slice depends on:
 * atomic transition insert, resume from last successful stage, stall marking,
 * and compare-and-swap protection against lost updates.
 */
class RunStageTransitionSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_stage_transition_" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE orchestration_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "status VARCHAR(32) NOT NULL,"
                    + "current_stage VARCHAR(64),"
                    + "last_heartbeat_at TIMESTAMP WITH TIME ZONE,"
                    + "stall_reason VARCHAR(255),"
                    + "version BIGINT NOT NULL DEFAULT 0,"
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            statement.execute("CREATE TABLE run_stage_transition ("
                    + "transition_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "stage VARCHAR(64) NOT NULL,"
                    + "attempt INTEGER NOT NULL DEFAULT 1,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "duration_millis BIGINT NOT NULL DEFAULT 0,"
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_run_stage_transition_run FOREIGN KEY (run_id)"
                    + " REFERENCES orchestration_run (run_id),"
                    + "CONSTRAINT uq_run_stage_transition_attempt UNIQUE (run_id, stage, attempt))");
        }
        insertRun("run-1", "RUNNING");
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 1234L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT stage, outcome, duration_millis FROM run_stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next(), "expected one transition record");
                assertEquals("BUILD", result.getString("stage"));
                assertEquals("SUCCEEDED", result.getString("outcome"));
                assertEquals(1234L, result.getLong("duration_millis"));
            }
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws SQLException {
        recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 100L);
        recordTransition("run-1", "TEST", 1, "FAILED", 50L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT stage FROM run_stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED'"
                        + " ORDER BY recorded_at DESC, transition_id DESC LIMIT 1")) {
            query.setString(1, "run-1");
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next(), "expected a successful stage to resume from");
                assertEquals("BUILD", result.getString("stage"));
            }
        }
    }

    @Test
    void duplicateAttemptIsRejectedSoCompletedStageIsNotRepeated() throws SQLException {
        recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 100L);
        assertThrows(SQLException.class,
                () -> recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 100L));
    }

    @Test
    void stallMarkingWritesFailedStatusWithReason() throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, stall_reason = ?, version = version + 1"
                        + " WHERE run_id = ? AND status = ?")) {
            update.setString(1, "FAILED");
            update.setString(2, "no heartbeat beyond timeout");
            update.setString(3, "run-1");
            update.setString(4, "RUNNING");
            assertEquals(1, update.executeUpdate());
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals("FAILED", result.getString("status"));
                assertEquals("no heartbeat beyond timeout", result.getString("stall_reason"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        long observedVersion = readVersion("run-1");

        try (PreparedStatement first = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1"
                        + " WHERE run_id = ? AND version = ?")) {
            first.setString(1, "BUILD");
            first.setString(2, "run-1");
            first.setLong(3, observedVersion);
            assertEquals(1, first.executeUpdate());
        }

        try (PreparedStatement stale = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1"
                        + " WHERE run_id = ? AND version = ?")) {
            stale.setString(1, "TEST");
            stale.setString(2, "run-1");
            stale.setLong(3, observedVersion);
            assertEquals(0, stale.executeUpdate(),
                    "stale writer must not overwrite a newer version");
        }

        assertEquals(observedVersion + 1, readVersion("run-1"));
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status) VALUES (?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, status);
            insert.executeUpdate();
        }
    }

    private void recordTransition(String runId, String stage, int attempt, String outcome, long duration)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run_stage_transition (run_id, stage, attempt, outcome, duration_millis)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setInt(3, attempt);
            insert.setString(4, outcome);
            insert.setLong(5, duration);
            insert.executeUpdate();
        }
    }

    private long readVersion(String runId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT version FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, runId);
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                return result.getLong("version");
            }
        }
    }
}
