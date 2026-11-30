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

class RunStageTransitionSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE orchestration_run ("
                    + "run_id VARCHAR(64) PRIMARY KEY, status VARCHAR(32) NOT NULL, "
                    + "current_stage VARCHAR(64), last_heartbeat_at TIMESTAMP WITH TIME ZONE, "
                    + "stall_reason VARCHAR(255), created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "version BIGINT NOT NULL DEFAULT 0)");
            statement.execute("CREATE TABLE stage_transition ("
                    + "transition_id BIGINT AUTO_INCREMENT PRIMARY KEY, run_id VARCHAR(64) NOT NULL, "
                    + "stage VARCHAR(64) NOT NULL, outcome VARCHAR(32) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, sequence_no BIGINT NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1");
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1200L, 1L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals("BUILD", result.getString("stage"));
                assertEquals("SUCCEEDED", result.getString("outcome"));
                assertEquals(1200L, result.getLong("duration_millis"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-2");

        int first = casStage("run-2", "BUILD", "TEST");
        int second = casStage("run-2", "BUILD", "TEST");

        assertEquals(1, first);
        assertEquals(0, second);
    }

    @Test
    void duplicateSequenceForSameRunIsRejected() throws SQLException {
        insertRun("run-3");
        insertTransition("run-3", "BUILD", "SUCCEEDED", 10L, 1L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-3", "TEST", "SUCCEEDED", 20L, 1L));
    }

    @Test
    void stallDetectionSelectsRunsWithoutRecentHeartbeat() throws SQLException {
        insertRun("run-4");
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET last_heartbeat_at = ? WHERE run_id = ?")) {
            update.setTimestamp(1, new java.sql.Timestamp(System.currentTimeMillis() - 600_000L));
            update.setString(2, "run-4");
            update.executeUpdate();
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id FROM orchestration_run WHERE status = ? AND last_heartbeat_at < ?")) {
            query.setString(1, "RUNNING");
            query.setTimestamp(2, new java.sql.Timestamp(System.currentTimeMillis() - 300_000L));
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals("run-4", result.getString("run_id"));
            }
        }
    }

    private void insertRun(String runId) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status, current_stage) VALUES (?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, "RUNNING");
            insert.setString(3, "BUILD");
            insert.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long duration, long sequence)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_millis, sequence_no) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setString(3, outcome);
            insert.setLong(4, duration);
            insert.setLong(5, sequence);
            insert.executeUpdate();
        }
    }

    private int casStage(String runId, String expectedStage, String nextStage) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1 "
                        + "WHERE run_id = ? AND current_stage = ?")) {
            update.setString(1, nextStage);
            update.setString(2, runId);
            update.setString(3, expectedStage);
            return update.executeUpdate();
        }
    }
}
