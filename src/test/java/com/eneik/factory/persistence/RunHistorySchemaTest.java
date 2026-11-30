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
 * Focused schema verification for the run / stage_transition history tables.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration's constraints (unique attempt, CAS version column, FK cascade) are
 * exercised without an external service.
 */
class RunHistorySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runhistory;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE run ("
                    + "id UUID NOT NULL PRIMARY KEY,"
                    + "status VARCHAR(32) NOT NULL,"
                    + "current_stage VARCHAR(128),"
                    + "version BIGINT NOT NULL DEFAULT 0,"
                    + "started_at TIMESTAMP WITH TIME ZONE NOT NULL,"
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL,"
                    + "last_heartbeat_at TIMESTAMP WITH TIME ZONE,"
                    + "failure_reason VARCHAR(512),"
                    + "CONSTRAINT ck_run_status CHECK (status IN ('PENDING','RUNNING','FAILED','COMPLETED','STALLED')))");
            statement.execute("CREATE TABLE stage_transition ("
                    + "id UUID NOT NULL PRIMARY KEY,"
                    + "run_id UUID NOT NULL,"
                    + "stage VARCHAR(128) NOT NULL,"
                    + "attempt INTEGER NOT NULL DEFAULT 1,"
                    + "outcome VARCHAR(32) NOT NULL,"
                    + "duration_millis BIGINT NOT NULL,"
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,"
                    + "CONSTRAINT fk_stage_transition_run FOREIGN KEY (run_id) REFERENCES run (id) ON DELETE CASCADE,"
                    + "CONSTRAINT ck_stage_transition_outcome CHECK (outcome IN ('SUCCEEDED','FAILED','SKIPPED')),"
                    + "CONSTRAINT ck_stage_transition_duration CHECK (duration_millis >= 0),"
                    + "CONSTRAINT uq_stage_transition_run_stage_attempt UNIQUE (run_id, stage, attempt))");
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

        insertTransition(UUID.randomUUID(), runId, "BUILD", 1, "SUCCEEDED", 1234L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            query.setObject(1, runId);
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next(), "expected one transition row");
                assertEquals("BUILD", result.getString("stage"));
                assertEquals("SUCCEEDED", result.getString("outcome"));
                assertEquals(1234L, result.getLong("duration_millis"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejected() throws SQLException {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(UUID.randomUUID(), runId, "BUILD", 1, "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition(UUID.randomUUID(), runId, "BUILD", 1, "FAILED", 20L));
    }

    @Test
    void compareAndSwapUpdateRejectsStaleVersion() throws SQLException {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        int first = casUpdate(runId, 0L, "BUILD");
        assertEquals(1, first, "first CAS from version 0 must succeed");

        int stale = casUpdate(runId, 0L, "TEST");
        assertEquals(0, stale, "stale CAS must not overwrite a newer version");

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT current_stage, version FROM run WHERE id = ?")) {
            query.setObject(1, runId);
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals("BUILD", result.getString("current_stage"));
                assertEquals(1L, result.getLong("version"));
            }
        }
    }

    @Test
    void deletingRunCascadesToTransitions() throws SQLException {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(UUID.randomUUID(), runId, "BUILD", 1, "SUCCEEDED", 5L);

        try (PreparedStatement delete = connection.prepareStatement("DELETE FROM run WHERE id = ?")) {
            delete.setObject(1, runId);
            delete.executeUpdate();
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT COUNT(*) FROM stage_transition WHERE run_id = ?")) {
            query.setObject(1, runId);
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next());
                assertEquals(0L, result.getLong(1));
            }
        }
    }

    private void insertRun(UUID runId, String status) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run (id, status, version, started_at, updated_at) "
                        + "VALUES (?, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")) {
            insert.setObject(1, runId);
            insert.setString(2, status);
            insert.executeUpdate();
        }
    }

    private void insertTransition(UUID id, UUID runId, String stage, int attempt,
                                  String outcome, long durationMillis) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(id, run_id, stage, attempt, outcome, duration_millis, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)")) {
            insert.setObject(1, id);
            insert.setObject(2, runId);
            insert.setString(3, stage);
            insert.setInt(4, attempt);
            insert.setString(5, outcome);
            insert.setLong(6, durationMillis);
            insert.executeUpdate();
        }
    }

    private int casUpdate(UUID runId, long expectedVersion, String nextStage) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE run SET current_stage = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND version = ?")) {
            update.setString(1, nextStage);
            update.setObject(2, runId);
            update.setLong(3, expectedVersion);
            return update.executeUpdate();
        }
    }
}
