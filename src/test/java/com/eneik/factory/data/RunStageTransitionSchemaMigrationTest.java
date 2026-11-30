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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run/stage-transition history schema: atomic transition write,
 * compare-and-swap on the run row, and stall marking.
 */
class RunStageTransitionSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_schema;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE orchestration_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY, "
                    + "status VARCHAR(32) NOT NULL, "
                    + "current_stage VARCHAR(64), "
                    + "last_heartbeat_at TIMESTAMP WITH TIME ZONE, "
                    + "stall_reason VARCHAR(255), "
                    + "version BIGINT NOT NULL DEFAULT 0, "
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT ck_orchestration_run_status CHECK "
                    + "(status IN ('PENDING','RUNNING','SUCCEEDED','FAILED','STALLED')))");
            statement.execute("CREATE TABLE stage_transition ("
                    + "transition_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, "
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "stage VARCHAR(64) NOT NULL, "
                    + "outcome VARCHAR(32) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, "
                    + "sequence_no BIGINT NOT NULL, "
                    + "occurred_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) "
                    + "REFERENCES orchestration_run (run_id), "
                    + "CONSTRAINT ck_stage_transition_outcome CHECK "
                    + "(outcome IN ('SUCCEEDED','FAILED','SKIPPED','STALLED')), "
                    + "CONSTRAINT ck_stage_transition_duration_non_negative CHECK (duration_millis >= 0), "
                    + "CONSTRAINT ck_stage_transition_sequence_positive CHECK (sequence_no > 0), "
                    + "CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS stage_transition");
            statement.execute("DROP TABLE IF EXISTS orchestration_run");
        }
        connection.close();
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1200L, 1L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet resultSet = query.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals("run-1", resultSet.getString("run_id"));
                assertEquals("BUILD", resultSet.getString("stage"));
                assertEquals("SUCCEEDED", resultSet.getString("outcome"));
                assertEquals(1200L, resultSet.getLong("duration_millis"));
            }
        }
    }

    @Test
    void duplicateSequenceForSameRunIsRejected() throws SQLException {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "BUILD", "SUCCEEDED", 100L, 1L);
        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "TEST", "SUCCEEDED", 100L, 1L));
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-3", "RUNNING");
        assertEquals(1, casUpdate("run-3", 0L, "RUNNING", "BUILD"));
        assertEquals(0, casUpdate("run-3", 0L, "RUNNING", "TEST"));
        assertEquals("BUILD", currentStage("run-3"));
    }

    @Test
    void stallMarkingRecordsReason() throws SQLException {
        insertRun("run-4", "RUNNING");
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, stall_reason = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ?")) {
            update.setString(1, "STALLED");
            update.setString(2, "no heartbeat beyond timeout");
            update.setString(3, "run-4");
            update.setString(4, "RUNNING");
            assertEquals(1, update.executeUpdate());
        }
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, "run-4");
            try (ResultSet resultSet = query.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals("STALLED", resultSet.getString("status"));
                assertEquals("no heartbeat beyond timeout", resultSet.getString("stall_reason"));
            }
        }
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status) VALUES (?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, status);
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

    private int casUpdate(String runId, long expectedVersion, String expectedStatus, String newStage)
            throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1 "
                        + "WHERE run_id = ? AND version = ? AND status = ?")) {
            update.setString(1, newStage);
            update.setString(2, runId);
            update.setLong(3, expectedVersion);
            update.setString(4, expectedStatus);
            return update.executeUpdate();
        }
    }

    private String currentStage(String runId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT current_stage FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, runId);
            try (ResultSet resultSet = query.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getString("current_stage");
            }
        }
    }
}
