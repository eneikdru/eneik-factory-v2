package com.eneik.factory.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RunHistorySchemaTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-01-01T00:00:00Z");

    private Connection connection;

    @BeforeEach
    void migrate() throws SQLException {
        String url = "jdbc:h2:mem:runhistory;DB_CLOSE_DELAY=-1;MODE=PostgreSQL";
        Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .load()
                .migrate();
        connection = DriverManager.getConnection(url, "sa", "");
    }

    @Test
    void transitionIsStoredWithRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1");
        insertTransition(1L, "run-1", "build", 1, "SUCCEEDED", 1200L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT outcome, duration_ms FROM stage_transition WHERE run_id = ? AND stage = ?")) {
            ps.setString(1, "run-1");
            ps.setString(2, "build");
            try (ResultSet rs = ps.executeQuery()) {
                assertEquals(true, rs.next());
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1200L, rs.getLong("duration_ms"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejected() throws SQLException {
        insertRun("run-2");
        insertTransition(2L, "run-2", "test", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class,
                () -> insertTransition(3L, "run-2", "test", 1, "FAILED", 20L));
    }

    @Test
    void compareAndSwapUpdateRejectsStaleVersion() throws SQLException {
        insertRun("run-3");

        int first = casUpdate("run-3", 0L, "COMPLETED");
        assertEquals(1, first);

        int stale = casUpdate("run-3", 0L, "FAILED");
        assertEquals(0, stale);
    }

    private int casUpdate(String runId, long expectedVersion, String newStatus) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run_history SET status = ?, version = version + 1, updated_at = ? "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setTimestamp(2, Timestamp.from(FIXED_NOW));
            ps.setString(3, runId);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }

    private void insertRun(String runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run_history (run_id, status, current_stage, last_heartbeat, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "RUNNING");
            ps.setString(3, "build");
            ps.setTimestamp(4, Timestamp.from(FIXED_NOW));
            ps.setLong(5, 0L);
            ps.setTimestamp(6, Timestamp.from(FIXED_NOW));
            ps.setTimestamp(7, Timestamp.from(FIXED_NOW));
            ps.executeUpdate();
        }
    }

    private void insertTransition(long id, String runId, String stage, int attempt,
                                  String outcome, long durationMs) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (transition_id, run_id, stage, attempt, outcome, duration_ms, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, id);
            ps.setString(2, runId);
            ps.setString(3, stage);
            ps.setInt(4, attempt);
            ps.setString(5, outcome);
            ps.setLong(6, durationMs);
            ps.setTimestamp(7, Timestamp.from(FIXED_NOW));
            ps.executeUpdate();
        }
    }
}
