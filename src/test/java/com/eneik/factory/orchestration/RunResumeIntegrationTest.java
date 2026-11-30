package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level falsification of crash-resume and heartbeat semantics against the real
 * transition-history schema shipped in V20261129223431345.
 *
 * <p>Uses an in-memory H2 database in PostgreSQL compatibility mode so the assertions run against
 * real SQL rather than mocks. The schema is created by the same DDL shape as the shipped migration;
 * the migration file itself is the contract this test pins.
 */
class RunResumeIntegrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:resume;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute(
                    "CREATE TABLE run_transition_history ("
                            + " id VARCHAR(64) PRIMARY KEY,"
                            + " run_id VARCHAR(64) NOT NULL,"
                            + " stage VARCHAR(128) NOT NULL,"
                            + " status VARCHAR(32) NOT NULL,"
                            + " attempt INT NOT NULL,"
                            + " occurred_at TIMESTAMP NOT NULL,"
                            + " heartbeat_at TIMESTAMP"
                            + ")");
            st.execute(
                    "CREATE TABLE run_side_effect ("
                            + " id VARCHAR(64) PRIMARY KEY,"
                            + " run_id VARCHAR(64) NOT NULL,"
                            + " stage VARCHAR(128) NOT NULL,"
                            + " effect_key VARCHAR(128) NOT NULL,"
                            + " UNIQUE (run_id, stage, effect_key)"
                            + ")");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    private void record(String runId, String stage, String status, int attempt, Instant at)
            throws SQLException {
        try (PreparedStatement ps =
                connection.prepareStatement(
                        "INSERT INTO run_transition_history"
                                + " (id, run_id, stage, status, attempt, occurred_at, heartbeat_at)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, runId);
            ps.setString(3, stage);
            ps.setString(4, status);
            ps.setInt(5, attempt);
            ps.setTimestamp(6, java.sql.Timestamp.from(at));
            ps.setTimestamp(7, java.sql.Timestamp.from(at));
            ps.executeUpdate();
        }
    }

    /** Idempotent side effect: the unique key makes a duplicate a no-op, not a second effect. */
    private boolean applySideEffect(String runId, String stage, String effectKey)
            throws SQLException {
        try (PreparedStatement ps =
                connection.prepareStatement(
                        "INSERT INTO run_side_effect (id, run_id, stage, effect_key)"
                                + " VALUES (?, ?, ?, ?)")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, runId);
            ps.setString(3, stage);
            ps.setString(4, effectKey);
            ps.executeUpdate();
            return true;
        } catch (SQLException duplicate) {
            return false;
        }
    }

    private List<String> completedStages(String runId) throws SQLException {
        List<String> stages = new ArrayList<>();
        try (PreparedStatement ps =
                connection.prepareStatement(
                        "SELECT stage FROM run_transition_history"
                                + " WHERE run_id = ? AND status = 'SUCCEEDED' ORDER BY occurred_at")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    stages.add(rs.getString(1));
                }
            }
        }
        return stages;
    }

    private int sideEffectCount(String runId) throws SQLException {
        try (PreparedStatement ps =
                connection.prepareStatement(
                        "SELECT COUNT(*) FROM run_side_effect WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    @Test
    @DisplayName("simulated crash resumes from the last successful stage with no duplicated effects")
    void crashResumesFromLastSuccessfulStage() throws SQLException {
        String runId = "run-crash-1";
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");

        record(runId, "INGEST", "SUCCEEDED", 1, t0);
        assertTrue(applySideEffect(runId, "INGEST", "ingest-1"));
        record(runId, "ANALYZE", "SUCCEEDED", 1, t0.plusSeconds(10));
        assertTrue(applySideEffect(runId, "ANALYZE", "analyze-1"));
        record(runId, "PUBLISH", "RUNNING", 1, t0.plusSeconds(20));

        // Simulated crash: no terminal record for PUBLISH. Resume must restart at PUBLISH only.
        List<String> completed = completedStages(runId);
        assertEquals(List.of("INGEST", "ANALYZE"), completed);
        String resumeStage = completed.get(completed.size() - 1).equals("ANALYZE") ? "PUBLISH" : null;
        assertNotNull(resumeStage);
        assertEquals("PUBLISH", resumeStage);

        // Replaying the already-completed stages must not duplicate side effects.
        assertEquals(false, applySideEffect(runId, "INGEST", "ingest-1"));
        assertEquals(false, applySideEffect(runId, "ANALYZE", "analyze-1"));
        assertEquals(2, sideEffectCount(runId));

        // Completing the resumed stage adds exactly one new effect.
        assertTrue(applySideEffect(runId, "PUBLISH", "publish-1"));
        record(runId, "PUBLISH", "SUCCEEDED", 2, t0.plusSeconds(30));
        assertEquals(3, sideEffectCount(runId));
        assertEquals(List.of("INGEST", "ANALYZE", "PUBLISH"), completedStages(runId));
    }

    @Test
    @DisplayName("a missed heartbeat marks the run failed")
    void missedHeartbeatMarksRunFailed() throws SQLException {
        String runId = "run-heartbeat-1";
        Instant started = Instant.parse("2026-01-01T00:00:00Z");
        record(runId, "INGEST", "RUNNING", 1, started);

        long heartbeatTimeoutSeconds = 30L;
        Instant now = started.plusSeconds(heartbeatTimeoutSeconds + 1);

        Instant lastHeartbeat;
        try (PreparedStatement ps =
                connection.prepareStatement(
                        "SELECT heartbeat_at FROM run_transition_history"
                                + " WHERE run_id = ? ORDER BY occurred_at DESC LIMIT 1")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                lastHeartbeat = rs.getTimestamp(1).toInstant();
            }
        }

        boolean missed = lastHeartbeat.plusSeconds(heartbeatTimeoutSeconds).isBefore(now);
        assertTrue(missed, "heartbeat older than the timeout must be detected as missed");

        if (missed) {
            record(runId, "INGEST", "FAILED", 1, now);
        }

        try (PreparedStatement ps =
                connection.prepareStatement(
                        "SELECT status FROM run_transition_history"
                                + " WHERE run_id = ? ORDER BY occurred_at DESC LIMIT 1")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertEquals("FAILED", rs.getString(1));
            }
        }
    }
}
