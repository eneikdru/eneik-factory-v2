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
 * Focused verification of the run / stage-transition history schema and its
 * compare-and-swap guard. Uses an in-memory H2 database in PostgreSQL mode so
 * the test is reproducible and needs no external service.
 */
class RunStageTransitionMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE orchestration_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "status VARCHAR(32) NOT NULL,"
                    + "current_stage VARCHAR(64),"
                    + "last_heartbeat_at TIMESTAMP WITH TIME ZONE,"
                    + "stall_reason VARCHAR(255),"
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "version BIGINT NOT NULL DEFAULT 0)");
            statement.execute("CREATE TABLE stage_transition ("
                    + "transition_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "stage VARCHAR(64) NOT NULL,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "duration_millis BIGINT NOT NULL,"
                    + "sequence_no BIGINT NOT NULL,"
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES orchestration_run (run_id),"
                    + "CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING", 0L);
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1200L, 1L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("run-1", rs.getString("run_id"));
                assertEquals("BUILD", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1200L, rs.getLong("duration_millis"));
            }
        }
    }

    @Test
    void duplicateSequenceForSameRunIsRejected() throws SQLException {
        insertRun("run-2", "RUNNING", 0L);
        insertTransition("run-2", "BUILD", "SUCCEEDED", 100L, 1L);
        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "TEST", "SUCCEEDED", 100L, 1L));
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-3", "RUNNING", 0L);

        int first = casUpdateStatus("run-3", "RUNNING", "COMPLETED", 0L);
        int second = casUpdateStatus("run-3", "RUNNING", "FAILED", 0L);

        assertEquals(1, first, "first CAS must win");
        assertEquals(0, second, "stale CAS must not overwrite the winner");
        assertEquals("COMPLETED", readStatus("run-3"));
    }

    @Test
    void stallReasonIsPersistedForTimedOutRun() throws SQLException {
        insertRun("run-4", "RUNNING", 0L);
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
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("STALLED", rs.getString("status"));
                assertEquals("no heartbeat beyond timeout", rs.getString("stall_reason"));
            }
        }
    }

    private void insertRun(String runId, String status, long version) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status, version) VALUES (?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, status);
            insert.setLong(3, version);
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

    private int casUpdateStatus(String runId, String expectedStatus, String newStatus, long expectedVersion)
            throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ? AND version = ?")) {
            update.setString(1, newStatus);
            update.setString(2, runId);
            update.setString(3, expectedStatus);
            update.setLong(4, expectedVersion);
            return update.executeUpdate();
        }
    }

    private String readStatus(String runId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status FROM orchestration_run WHERE run_id = ?")) {
            query.setString(1, runId);
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next());
                return rs.getString("status");
            }
        }
    }
}
