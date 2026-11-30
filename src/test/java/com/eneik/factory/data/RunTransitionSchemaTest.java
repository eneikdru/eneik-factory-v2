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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema tests for the run / stage-transition history slice.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class RunTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_history_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)));
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String ddl = raw.trim();
                if (ddl.isEmpty() || ddl.startsWith("--")) {
                    continue;
                }
                statement.execute(ddl);
            }
        }
    }

    private void insertRun(String runId, String status, String lastSuccessfulStage, long version)
            throws SQLException {
        Instant now = Instant.parse("2026-11-29T22:34:31Z");
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status, current_stage, last_successful_stage, "
                        + "version, started_at, updated_at, last_heartbeat_at) "
                        + "VALUES (?, ?, NULL, ?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setString(3, lastSuccessfulStage);
            ps.setLong(4, version);
            ps.setTimestamp(5, Timestamp.from(now));
            ps.setTimestamp(6, Timestamp.from(now));
            ps.setTimestamp(7, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    private void recordTransition(String runId, String stage, int attempt, String outcome, long durationMillis)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setInt(3, attempt);
            ps.setString(4, outcome);
            ps.setLong(5, durationMillis);
            ps.setTimestamp(6, Timestamp.from(Instant.parse("2026-11-29T22:34:31Z")));
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING", null, 0L);
        recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 1234L);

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
    void duplicateCompletionOfSameStageAttemptIsRejected() throws Exception {
        insertRun("run-2", "RUNNING", null, 0L);
        recordTransition("run-2", "TEST", 1, "SUCCEEDED", 10L);
        assertThrows(SQLException.class, () -> recordTransition("run-2", "TEST", 1, "SUCCEEDED", 10L));
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws Exception {
        insertRun("run-3", "RUNNING", "BUILD", 1L);
        recordTransition("run-3", "BUILD", 1, "SUCCEEDED", 10L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT last_successful_stage FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-3");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("BUILD", rs.getString(1));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws Exception {
        insertRun("run-4", "RUNNING", null, 0L);

        int first = casStatus("run-4", 0L, "SUCCEEDED");
        int second = casStatus("run-4", 0L, "FAILED");

        assertEquals(1, first);
        assertEquals(0, second);
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-4");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SUCCEEDED", rs.getString(1));
            }
        }
    }

    private int casStatus(String runId, long expectedVersion, String newStatus) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, version = version + 1, updated_at = ? "
                        + "WHERE run_id = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setTimestamp(2, Timestamp.from(Instant.parse("2026-11-29T22:34:31Z")));
            ps.setString(3, runId);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }

    @Test
    void stallDetectionCanMarkRunFailedWithReason() throws Exception {
        insertRun("run-5", "RUNNING", null, 0L);

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = ?, stall_reason = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ?")) {
            ps.setString(1, "STALLED");
            ps.setString(2, "no heartbeat beyond timeout");
            ps.setString(3, "run-5");
            ps.setString(4, "RUNNING");
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, "run-5");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("STALLED", rs.getString("status"));
                assertEquals("no heartbeat beyond timeout", rs.getString("stall_reason"));
            }
        }
    }
}
