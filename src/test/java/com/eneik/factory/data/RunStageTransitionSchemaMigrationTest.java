package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
 * Verifies the run/stage-transition history schema introduced by
 * V20261129223431345__create_run_and_stage_transition.sql.
 *
 * <p>Uses an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration SQL is exercised as written, without a live PostgreSQL instance.
 */
class RunStageTransitionSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private static void applyMigration(Connection connection) throws IOException, SQLException {
        String sql = readResource(MIGRATION);
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private static String readResource(String path) throws IOException {
        try (InputStream in = RunStageTransitionSchemaMigrationTest.class
                .getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "migration resource not found: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status, last_heartbeat_at) VALUES (?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setTimestamp(3, Timestamp.from(Instant.parse("2026-11-29T22:34:31Z")));
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, int attempt, String outcome, long duration)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, duration);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "BUILD", 1, "SUCCEEDED", 1234L);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT run_id, stage, outcome, duration_millis FROM stage_transition")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("BUILD", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_millis"));
        }
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws SQLException {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "BUILD", 1, "SUCCEEDED", 10L);
        insertTransition("run-2", "TEST", 1, "SUCCEEDED", 20L);
        insertTransition("run-2", "DEPLOY", 1, "FAILED", 30L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY recorded_at DESC, transition_id DESC LIMIT 1")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("TEST", rs.getString("stage"));
            }
        }
    }

    @Test
    void stallDetectionFindsRunsWithoutRecentHeartbeat() throws SQLException {
        insertRun("run-3", "RUNNING");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET last_heartbeat_at = ? WHERE run_id = ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-11-29T20:00:00Z")));
            ps.setString(2, "run-3");
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id FROM orchestration_run WHERE status = 'RUNNING' "
                        + "AND last_heartbeat_at < ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-11-29T22:00:00Z")));
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("run-3", rs.getString("run_id"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdateOnSameAttempt() throws SQLException {
        insertRun("run-4", "RUNNING");
        insertTransition("run-4", "BUILD", 1, "SUCCEEDED", 5L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-4", "BUILD", 1, "FAILED", 6L),
                "unique (run_id, stage, attempt) must reject a second write for the same attempt");
    }

    @Test
    void optimisticVersionGuardRejectsStaleUpdate() throws SQLException {
        insertRun("run-5", "RUNNING");

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, "COMPLETED");
            ps.setString(2, "run-5");
            ps.setLong(3, 0L);
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, "FAILED");
            ps.setString(2, "run-5");
            ps.setLong(3, 0L);
            assertEquals(0, ps.executeUpdate(), "stale version must not overwrite a newer state");
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws SQLException {
        insertRun("run-6", "RUNNING");
        assertThrows(SQLException.class,
                () -> insertTransition("run-6", "BUILD", 1, "NOT_A_REAL_OUTCOME", 1L));
    }
}
