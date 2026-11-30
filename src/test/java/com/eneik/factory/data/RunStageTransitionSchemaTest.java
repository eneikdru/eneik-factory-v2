package com.eneik.factory.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused schema verification for the run / stage-transition history migration.
 * Runs the real migration against an in-memory H2 database in PostgreSQL mode.
 */
class RunStageTransitionSchemaTest {

    private static final String URL =
            "jdbc:h2:mem:run_stage_transition_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

    private Connection connection;

    @BeforeEach
    void migrate() throws SQLException {
        Flyway.configure()
                .dataSource(URL, "sa", "")
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load()
                .migrate();
        connection = DriverManager.getConnection(URL, "sa", "");
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1");
        insertTransition("run-1", "build", "SUCCEEDED", 1200L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM run_stage_transition")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("build", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1200L, rs.getLong("duration_ms"));
        }
    }

    @Test
    void duplicateStageForSameRunIsRejectedByCompareAndSwapGuard() throws SQLException {
        insertRun("run-2");
        insertTransition("run-2", "test", "SUCCEEDED", 500L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "test", "FAILED", 900L));
    }

    @Test
    void transitionForUnknownRunIsRejectedByForeignKey() {
        assertThrows(SQLException.class,
                () -> insertTransition("run-missing", "build", "SUCCEEDED", 10L));
    }

    @Test
    void negativeDurationIsRejected() throws SQLException {
        insertRun("run-3");
        assertThrows(SQLException.class,
                () -> insertTransition("run-3", "build", "SUCCEEDED", -1L));
    }

    @Test
    void stallDetectionQueryFindsRunWithStaleHeartbeat() throws SQLException {
        insertRun("run-4");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET last_heartbeat_at = ? WHERE run_id = ?")) {
            ps.setTimestamp(1, Timestamp.valueOf("2020-01-01 00:00:00"));
            ps.setString(2, "run-4");
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM run WHERE status = 'RUNNING' AND last_heartbeat_at < ?")) {
            ps.setTimestamp(1, Timestamp.valueOf("2020-01-01 00:05:00"));
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }
    }

    private void insertRun(String runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (run_id, status, current_stage, last_heartbeat_at, started_at) "
                        + "VALUES (?, 'RUNNING', NULL, ?, ?)")) {
            Timestamp now = Timestamp.valueOf("2020-01-01 00:00:00");
            ps.setString(1, runId);
            ps.setTimestamp(2, now);
            ps.setTimestamp(3, now);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run_stage_transition "
                        + "(run_id, stage, outcome, duration_ms, recorded_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, durationMs);
            ps.setTimestamp(5, Timestamp.valueOf("2020-01-01 00:00:00"));
            ps.executeUpdate();
        }
    }
}
