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
 * Focused schema verification for run and stage-transition history.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration's constraints (FK, unique, check) are exercised without external infra.
 * The migration file is loaded verbatim from the classpath so the test asserts the
 * shipped DDL, not a hand-copied duplicate.
 */
class RunHistorySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runhistory;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql;
        try (var in = getClass().getResourceAsStream(
                "/db/migration/V20261129223431345__create_run_and_stage_transition_history.sql")) {
            assertTrue(in != null, "migration file must be on the classpath");
            sql = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private long insertRun(String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (status, current_stage, last_heartbeat) VALUES (?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, status);
            ps.setString(2, "stage-a");
            ps.setTimestamp(3, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                assertTrue(keys.next(), "generated key expected");
                return keys.getLong(1);
            }
        }
    }

    private void insertTransition(long runId, String stage, int attempt, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_ms) VALUES (?, ?, ?, ?, ?)")) {
            ps.setLong(1, runId);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, durationMs);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        long runId = insertRun("RUNNING");
        insertTransition(runId, "stage-a", 1, "SUCCEEDED", 1234L);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            assertTrue(rs.next());
            assertEquals(runId, rs.getLong("run_id"));
            assertEquals("stage-a", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_ms"));
        }
    }

    @Test
    void duplicateStageAttemptIsRejected() throws Exception {
        long runId = insertRun("RUNNING");
        insertTransition(runId, "stage-a", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class,
                () -> insertTransition(runId, "stage-a", 1, "FAILED", 20L));
    }

    @Test
    void transitionRequiresExistingRun() {
        assertThrows(SQLException.class,
                () -> insertTransition(999_999L, "stage-a", 1, "SUCCEEDED", 5L));
    }

    @Test
    void invalidOutcomeIsRejected() throws Exception {
        long runId = insertRun("RUNNING");
        assertThrows(SQLException.class,
                () -> insertTransition(runId, "stage-a", 1, "MAYBE", 5L));
    }

    @Test
    void conditionalStatusUpdateIsAtomicAndPreventsLostUpdate() throws Exception {
        long runId = insertRun("RUNNING");

        int first;
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET status = ?, updated_at = now() WHERE id = ? AND status = ?")) {
            ps.setString(1, "COMPLETED");
            ps.setLong(2, runId);
            ps.setString(3, "RUNNING");
            first = ps.executeUpdate();
        }
        assertEquals(1, first, "first conditional update must win");

        int second;
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET status = ?, updated_at = now() WHERE id = ? AND status = ?")) {
            ps.setString(1, "FAILED");
            ps.setLong(2, runId);
            ps.setString(3, "RUNNING");
            second = ps.executeUpdate();
        }
        assertEquals(0, second, "stale conditional update must not resurrect a terminal run");
    }

    @Test
    void stallDetectionQueryFindsRunsWithStaleHeartbeat() throws Exception {
        long stale = insertRun("RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET last_heartbeat = ? WHERE id = ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2025-01-01T00:00:00Z")));
            ps.setLong(2, stale);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT id FROM run WHERE status = ? AND last_heartbeat < ?")) {
            ps.setString(1, "RUNNING");
            ps.setTimestamp(2, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "stale run must be detected");
                assertEquals(stale, rs.getLong("id"));
            }
        }
    }
}
