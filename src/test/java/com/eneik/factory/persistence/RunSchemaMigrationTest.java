package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / stage_transition migration.
 *
 * <p>Runs against an in-memory H2 database in MySQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class RunSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_schema;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223431345__create_run_and_stage_transition.sql'");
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
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1200L);

        try (Statement statement = connection.createStatement();
             var rows = statement.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            assertEquals(true, rows.next());
            assertEquals("run-1", rows.getString("run_id"));
            assertEquals("BUILD", rows.getString("stage"));
            assertEquals("SUCCEEDED", rows.getString("outcome"));
            assertEquals(1200L, rows.getLong("duration_ms"));
        }
    }

    @Test
    void completedStageCannotBeRecordedTwice() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "BUILD", "SUCCEEDED", 100L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "BUILD", "SUCCEEDED", 200L));
    }

    @Test
    void guardedStatusUpdatePreventsLostUpdate() throws Exception {
        insertRun("run-3", "RUNNING");

        int first = guardedStatusUpdate("run-3", "RUNNING", "COMPLETED");
        int second = guardedStatusUpdate("run-3", "RUNNING", "FAILED");

        assertEquals(1, first);
        assertEquals(0, second);
    }

    private void insertRun(String id, String status) throws SQLException {
        Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO run (id, status, current_stage, last_heartbeat, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, id);
            statement.setString(2, status);
            statement.setString(3, "BUILD");
            statement.setTimestamp(4, now);
            statement.setTimestamp(5, now);
            statement.setTimestamp(6, now);
            statement.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long durationMs)
            throws SQLException {
        Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, stage);
            statement.setString(3, outcome);
            statement.setLong(4, durationMs);
            statement.setTimestamp(5, now);
            statement.executeUpdate();
        }
    }

    private int guardedStatusUpdate(String runId, String expected, String next) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE run SET status = ?, updated_at = ? WHERE id = ? AND status = ?")) {
            statement.setString(1, next);
            statement.setTimestamp(2, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            statement.setString(3, runId);
            statement.setString(4, expected);
            return statement.executeUpdate();
        }
    }
}