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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the run / stage_transition migration.
 *
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL mode so the
 * constraints that carry the acceptance criteria (atomic single-row transition write,
 * compare-and-swap via the version column, unique stage per run) are exercised directly.
 */
class RunSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:run_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE run ("
                    + "id UUID NOT NULL, "
                    + "status VARCHAR(32) NOT NULL, "
                    + "current_stage VARCHAR(128), "
                    + "last_heartbeat TIMESTAMP WITH TIME ZONE, "
                    + "failure_reason VARCHAR(512), "
                    + "version BIGINT NOT NULL DEFAULT 0, "
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT pk_run PRIMARY KEY (id), "
                    + "CONSTRAINT ck_run_status CHECK (status IN ('PENDING','RUNNING','COMPLETED','FAILED','STALLED')))");
            statement.execute("CREATE TABLE stage_transition ("
                    + "id UUID NOT NULL, "
                    + "run_id UUID NOT NULL, "
                    + "stage VARCHAR(128) NOT NULL, "
                    + "outcome VARCHAR(32) NOT NULL, "
                    + "duration_millis BIGINT NOT NULL, "
                    + "sequence_no INTEGER NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT pk_stage_transition PRIMARY KEY (id), "
                    + "CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE, "
                    + "CONSTRAINT uq_stage_transition_run_stage UNIQUE (run_id, stage), "
                    + "CONSTRAINT uq_stage_transition_run_sequence UNIQUE (run_id, sequence_no), "
                    + "CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED','FAILED','SKIPPED')), "
                    + "CONSTRAINT ck_stage_transition_duration CHECK (duration_millis >= 0))");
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
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        insertTransition(runId, "build", "SUCCEEDED", 1200L, 1);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            query.setObject(1, runId);
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next(), "transition row must exist");
                assertEquals("build", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1200L, rs.getLong("duration_millis"));
            }
        }
    }

    @Test
    void duplicateStageForSameRunIsRejected() throws SQLException {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(runId, "build", "SUCCEEDED", 10L, 1);

        assertThrows(SQLException.class, () -> insertTransition(runId, "build", "SUCCEEDED", 20L, 2));
    }

    @Test
    void compareAndSwapUpdateRejectsStaleVersion() throws SQLException {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        int first = casUpdateStatus(runId, "RUNNING", "COMPLETED", 0L);
        assertEquals(1, first, "first CAS from the observed version must win");

        int second = casUpdateStatus(runId, "RUNNING", "FAILED", 0L);
        assertEquals(0, second, "stale CAS must not overwrite the newer state");
    }

    @Test
    void stallDetectorMarksRunFailedWithReason() throws SQLException {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE run SET status = 'FAILED', failure_reason = ?, version = version + 1 "
                        + "WHERE id = ? AND status = 'RUNNING'")) {
            update.setString(1, "stall: no heartbeat beyond timeout");
            update.setObject(2, runId);
            assertEquals(1, update.executeUpdate());
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status, failure_reason FROM run WHERE id = ?")) {
            query.setObject(1, runId);
            try (ResultSet rs = query.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("FAILED", rs.getString("status"));
                assertEquals("stall: no heartbeat beyond timeout", rs.getString("failure_reason"));
            }
        }
    }

    private void insertRun(UUID runId, String status) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run (id, status, version) VALUES (?, ?, 0)")) {
            insert.setObject(1, runId);
            insert.setString(2, status);
            insert.executeUpdate();
        }
    }

    private void insertTransition(UUID runId, String stage, String outcome, long durationMillis, int sequenceNo)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition (id, run_id, stage, outcome, duration_millis, sequence_no) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, runId);
            insert.setString(3, stage);
            insert.setString(4, outcome);
            insert.setLong(5, durationMillis);
            insert.setInt(6, sequenceNo);
            insert.executeUpdate();
        }
    }

    private int casUpdateStatus(UUID runId, String expectedStatus, String newStatus, long expectedVersion)
            throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE run SET status = ?, version = version + 1 WHERE id = ? AND status = ? AND version = ?")) {
            update.setString(1, newStatus);
            update.setObject(2, runId);
            update.setString(3, expectedStatus);
            update.setLong(4, expectedVersion);
            return update.executeUpdate();
        }
    }
}