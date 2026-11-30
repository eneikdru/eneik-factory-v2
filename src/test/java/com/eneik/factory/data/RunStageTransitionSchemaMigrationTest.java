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
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification for the run/stage-transition history migration.
 *
 * <p>Asserts that the migration applies cleanly, that a transition record is
 * written atomically with run id, stage, outcome and duration, and that the
 * optimistic version column enforces compare-and-swap semantics so concurrent
 * writers cannot silently lose an update.
 */
class RunStageTransitionSchemaMigrationTest {

    private static final String JDBC_URL =
            "jdbc:h2:mem:run_history_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL";

    @BeforeEach
    void migrate() {
        Flyway flyway = Flyway.configure()
                .dataSource(JDBC_URL, "sa", "")
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();
        flyway.clean();
        flyway.migrate();
    }

    @Test
    void transitionRecordIsStoredWithRunIdStageOutcomeAndDuration() throws Exception {
        try (Connection connection = DriverManager.getConnection(JDBC_URL, "sa", "")) {
            insertRun(connection, "run-1");
            insertTransition(connection, "run-1", "stage-a", "SUCCESS", 120L);

            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT run_id, stage, outcome, duration_ms FROM stage_transition_history WHERE run_id = ?")) {
                ps.setString(1, "run-1");
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next(), "transition record must be persisted");
                    assertEquals("run-1", rs.getString("run_id"));
                    assertEquals("stage-a", rs.getString("stage"));
                    assertEquals("SUCCESS", rs.getString("outcome"));
                    assertEquals(120L, rs.getLong("duration_ms"));
                }
            }
        }
    }

    @Test
    void duplicateStageForSameRunIsRejected() throws Exception {
        try (Connection connection = DriverManager.getConnection(JDBC_URL, "sa", "")) {
            insertRun(connection, "run-2");
            insertTransition(connection, "run-2", "stage-a", "SUCCESS", 10L);
            assertThrows(SQLException.class,
                    () -> insertTransition(connection, "run-2", "stage-a", "SUCCESS", 20L));
        }
    }

    @Test
    void compareAndSwapRejectsStaleVersion() throws Exception {
        try (Connection connection = DriverManager.getConnection(JDBC_URL, "sa", "")) {
            insertRun(connection, "run-3");

            int first = casUpdateStatus(connection, "run-3", "RUNNING", "COMPLETED", 0L);
            assertEquals(1, first, "first CAS with matching version must succeed");

            int stale = casUpdateStatus(connection, "run-3", "RUNNING", "FAILED", 0L);
            assertEquals(0, stale, "stale CAS must not overwrite a newer version");
        }
    }

    private static void insertRun(Connection connection, String runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run_history (run_id, status) VALUES (?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "RUNNING");
            ps.executeUpdate();
        }
    }

    private static void insertTransition(
            Connection connection, String runId, String stage, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition_history (run_id, stage, outcome, duration_ms) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, durationMs);
            ps.executeUpdate();
        }
    }

    private static int casUpdateStatus(
            Connection connection, String runId, String expected, String next, long expectedVersion)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run_history SET status = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ? AND version = ?")) {
            ps.setString(1, next);
            ps.setString(2, runId);
            ps.setString(3, expected);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }
}
