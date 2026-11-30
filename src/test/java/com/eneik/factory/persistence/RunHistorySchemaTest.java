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
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / stage-transition history migration.
 * Runs against an in-memory H2 database in MySQL compatibility mode so the
 * migration DDL is exercised exactly as written.
 */
class RunHistorySchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runhistory;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(MIGRATION)), java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String ddl = stripComments(raw).trim();
                if (!ddl.isEmpty()) {
                    statement.execute(ddl);
                }
            }
        }
    }

    private static String stripComments(String sql) {
        StringBuilder builder = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--")) {
                builder.append(line).append('\n');
            }
        }
        return builder.toString();
    }

    private void insertRun(String id, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO runs (id, status, version, created_at, updated_at) VALUES (?, ?, 0, ?, ?)")) {
            Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
            ps.setString(1, id);
            ps.setString(2, status);
            ps.setTimestamp(3, now);
            ps.setTimestamp(4, now);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, int attempt, String outcome, long duration)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transitions (run_id, stage, attempt, outcome, duration_millis, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, duration);
            ps.setTimestamp(6, Timestamp.from(Instant.parse("2026-01-01T00:00:01Z")));
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "BUILD", 1, "SUCCEEDED", 1234L);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT run_id, stage, outcome, duration_millis FROM stage_transitions")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("BUILD", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_millis"));
        }
    }

    @Test
    void completedStageCannotBeRecordedTwiceForSameAttempt() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "TEST", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "TEST", 1, "SUCCEEDED", 10L));
    }

    @Test
    void compareAndSwapRejectsStaleVersion() throws Exception {
        insertRun("run-3", "RUNNING");

        int first = casUpdate("run-3", 0L, "COMPLETED");
        assertEquals(1, first);

        int stale = casUpdate("run-3", 0L, "FAILED");
        assertEquals(0, stale, "stale version must not overwrite a newer state");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT status, version FROM runs WHERE id = 'run-3'")) {
            assertTrue(rs.next());
            assertEquals("COMPLETED", rs.getString("status"));
            assertEquals(1L, rs.getLong("version"));
        }
    }

    private int casUpdate(String runId, long expectedVersion, String newStatus) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE runs SET status = ?, version = version + 1, updated_at = ? "
                        + "WHERE id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setTimestamp(2, Timestamp.from(Instant.parse("2026-01-01T00:00:02Z")));
            ps.setString(3, runId);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws Exception {
        insertRun("run-4", "RUNNING");
        assertThrows(SQLException.class,
                () -> insertTransition("run-4", "DEPLOY", 1, "MAYBE", 5L));
    }

    @Test
    void heartbeatRowSupportsStallDetectionQuery() throws Exception {
        insertRun("run-5", "RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run_heartbeats (run_id, last_heartbeat_at) VALUES (?, ?)")) {
            ps.setString(1, "run-5");
            ps.setTimestamp(2, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM runs r JOIN run_heartbeats h ON h.run_id = r.id "
                        + "WHERE r.status = 'RUNNING' AND h.last_heartbeat_at < ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-01-01T00:05:00Z")));
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }
    }
}