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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the run and stage-transition history migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so
 * the test is reproducible and needs no external service. The migration file is
 * applied verbatim, which is the same artifact Flyway applies in production.
 */
class RunTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    @Test
    void stageTransitionStoresRunStageOutcomeAndDuration() throws Exception {
        Instant started = Instant.parse("2026-11-29T22:00:00Z");
        Instant finished = Instant.parse("2026-11-29T22:00:05Z");
        insertStageTransition("run-1", "build", 1, "SUCCEEDED", 5000L, started, finished);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next(), "expected one stored stage transition");
                assertEquals("run-1", rows.getString("run_id"));
                assertEquals("build", rows.getString("stage"));
                assertEquals("SUCCEEDED", rows.getString("outcome"));
                assertEquals(5000L, rows.getLong("duration_millis"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejectedByUniqueConstraint() throws Exception {
        Instant started = Instant.parse("2026-11-29T22:00:00Z");
        Instant finished = Instant.parse("2026-11-29T22:00:05Z");
        insertStageTransition("run-2", "test", 1, "SUCCEEDED", 5000L, started, finished);

        assertThrows(SQLException.class, () ->
                insertStageTransition("run-2", "test", 1, "FAILED", 10L, started, finished),
                "a second write for the same (run, stage, attempt) must be rejected");
    }

    @Test
    void duplicateRunTransitionSequenceIsRejected() throws Exception {
        insertRunTransition("run-3", 1, "PENDING", "RUNNING");
        assertThrows(SQLException.class, () -> insertRunTransition("run-3", 1, "RUNNING", "FAILED"),
                "a lost update on the same sequence must be rejected");
    }

    @Test
    void heartbeatVersionSupportsCompareAndSwap() throws Exception {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run_heartbeat (run_id, version, last_heartbeat_at) VALUES (?, ?, ?)")) {
            insert.setString(1, "run-4");
            insert.setLong(2, 0L);
            insert.setTimestamp(3, Timestamp.from(Instant.parse("2026-11-29T22:00:00Z")));
            insert.executeUpdate();
        }

        int first = casHeartbeat("run-4", 0L, Instant.parse("2026-11-29T22:00:10Z"));
        int stale = casHeartbeat("run-4", 0L, Instant.parse("2026-11-29T22:00:20Z"));

        assertEquals(1, first, "the first compare-and-swap must win");
        assertEquals(0, stale, "a stale compare-and-swap must not overwrite the newer heartbeat");
    }

    private void insertStageTransition(String runId, String stage, int attemptNo, String outcome,
            long durationMillis, Instant started, Instant finished) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, attempt_no, outcome, duration_millis, started_at, finished_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setInt(3, attemptNo);
            insert.setString(4, outcome);
            insert.setLong(5, durationMillis);
            insert.setTimestamp(6, Timestamp.from(started));
            insert.setTimestamp(7, Timestamp.from(finished));
            insert.executeUpdate();
        }
    }

    private void insertRunTransition(String runId, int sequenceNo, String from, String to)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run_transition (run_id, sequence_no, from_status, to_status) "
                        + "VALUES (?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setInt(2, sequenceNo);
            insert.setString(3, from);
            insert.setString(4, to);
            insert.executeUpdate();
        }
    }

    private int casHeartbeat(String runId, long expectedVersion, Instant heartbeatAt)
            throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE run_heartbeat SET version = version + 1, last_heartbeat_at = ? "
                        + "WHERE run_id = ? AND version = ?")) {
            update.setTimestamp(1, Timestamp.from(heartbeatAt));
            update.setString(2, runId);
            update.setLong(3, expectedVersion);
            return update.executeUpdate();
        }
    }
}
