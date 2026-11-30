package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Verifies the run and stage-transition history schema: atomic transition
 * writes, no repeated completed stage, stall marking and compare-and-swap
 * protection against lost updates.
 */
class RunTransitionHistorySchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_history;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws SQLException, IOException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String statementText : sql.split(";")) {
                String trimmed = statementText.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private String readMigration() throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            if (stream == null) {
                throw new IOException("Migration not found on classpath: " + MIGRATION);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void insertRun(String runId, String status, Instant heartbeat) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO orchestration_run "
                        + "(run_id, status, current_stage, last_heartbeat, version, created_at, updated_at) "
                        + "VALUES (?, ?, NULL, ?, 0, ?, ?)")) {
            Timestamp now = Timestamp.from(heartbeat);
            statement.setString(1, runId);
            statement.setString(2, status);
            statement.setTimestamp(3, now);
            statement.setTimestamp(4, now);
            statement.setTimestamp(5, now);
            statement.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome,
                                  long durationMillis, long sequenceNo) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO stage_transition "
                        + "(run_id, stage, outcome, duration_millis, sequence_no, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, stage);
            statement.setString(3, outcome);
            statement.setLong(4, durationMillis);
            statement.setLong(5, sequenceNo);
            statement.setTimestamp(6, Timestamp.from(Instant.parse("2026-11-29T22:34:31Z")));
            statement.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING", Instant.parse("2026-11-29T22:34:31Z"));
        insertTransition("run-1", "BUILD", "SUCCEEDED", 1234L, 1L);

        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT run_id, stage, outcome, duration_millis FROM stage_transition")) {
            assertTrue(resultSet.next());
            assertEquals("run-1", resultSet.getString("run_id"));
            assertEquals("BUILD", resultSet.getString("stage"));
            assertEquals("SUCCEEDED", resultSet.getString("outcome"));
            assertEquals(1234L, resultSet.getLong("duration_millis"));
        }
    }

    @Test
    void completedStageCannotBeRecordedTwice() throws SQLException {
        insertRun("run-2", "RUNNING", Instant.parse("2026-11-29T22:34:31Z"));
        insertTransition("run-2", "TEST", "SUCCEEDED", 10L, 1L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "TEST", "SUCCEEDED", 20L, 2L));
    }

    @Test
    void resumeReadsLastSuccessfulStage() throws SQLException {
        insertRun("run-3", "RUNNING", Instant.parse("2026-11-29T22:34:31Z"));
        insertTransition("run-3", "BUILD", "SUCCEEDED", 5L, 1L);
        insertTransition("run-3", "TEST", "SUCCEEDED", 6L, 2L);
        insertTransition("run-3", "DEPLOY", "FAILED", 7L, 3L);

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT stage FROM stage_transition "
                        + "WHERE run_id = ? AND outcome = 'SUCCEEDED' "
                        + "ORDER BY sequence_no DESC LIMIT 1")) {
            statement.setString(1, "run-3");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals("TEST", resultSet.getString("stage"));
            }
        }
    }

    @Test
    void stallDetectorMarksRunFailedWithReason() throws SQLException {
        insertRun("run-4", "RUNNING", Instant.parse("2026-11-29T20:00:00Z"));

        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'FAILED', stall_reason = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = 'RUNNING' AND last_heartbeat < ?")) {
            statement.setString(1, "no heartbeat beyond timeout");
            statement.setString(2, "run-4");
            statement.setTimestamp(3, Timestamp.from(Instant.parse("2026-11-29T21:00:00Z")));
            assertEquals(1, statement.executeUpdate());
        }

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status, stall_reason FROM orchestration_run WHERE run_id = ?")) {
            statement.setString(1, "run-4");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals("FAILED", resultSet.getString("status"));
                assertEquals("no heartbeat beyond timeout", resultSet.getString("stall_reason"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-5", "RUNNING", Instant.parse("2026-11-29T22:34:31Z"));

        int first = casUpdate("run-5", 0L, "BUILD");
        int second = casUpdate("run-5", 0L, "TEST");

        assertEquals(1, first);
        assertEquals(0, second);

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT current_stage, version FROM orchestration_run WHERE run_id = ?")) {
            statement.setString(1, "run-5");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals("BUILD", resultSet.getString("current_stage"));
                assertEquals(1L, resultSet.getLong("version"));
            }
        }
    }

    private int casUpdate(String runId, long expectedVersion, String stage) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE orchestration_run SET current_stage = ?, version = version + 1 "
                        + "WHERE run_id = ? AND version = ?")) {
            statement.setString(1, stage);
            statement.setString(2, runId);
            statement.setLong(3, expectedVersion);
            return statement.executeUpdate();
        }
    }
}
