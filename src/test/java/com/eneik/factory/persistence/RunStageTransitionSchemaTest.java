package com.eneik.factory.persistence;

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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the run / stage-transition schema contract.
 *
 * <p>Runs the real Flyway migration against an in-memory H2 database and
 * asserts the four behaviours the slice promises: atomic transition write,
 * idempotent resume, stall detection, and compare-and-swap on the run row.
 */
class RunStageTransitionSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223431345__run_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:runhistory;DB_CLOSE_DELAY=-1");
        connection.setAutoCommit(true);
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE DOMAIN IF NOT EXISTS TIMESTAMP WITH TIME ZONE AS TIMESTAMP WITH TIME ZONE");
        }
        for (String ddl : migrationStatements()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(ddl);
            }
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void transitionIsStoredWithRunIdStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING");
        recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 1200L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM run_stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next(), "transition row must exist");
                assertEquals("run-1", rows.getString("run_id"));
                assertEquals("BUILD", rows.getString("stage"));
                assertEquals("SUCCEEDED", rows.getString("outcome"));
                assertEquals(1200L, rows.getLong("duration_ms"));
            }
        }
    }

    @Test
    void completedStageCannotBeRecordedTwiceOnResume() throws SQLException {
        insertRun("run-2", "RUNNING");
        recordTransition("run-2", "TEST", 1, "SUCCEEDED", 800L);

        assertThrows(SQLException.class,
                () -> recordTransition("run-2", "TEST", 1, "SUCCEEDED", 800L),
                "unique (run_id, stage, attempt) must reject a repeated completed stage");
    }

    @Test
    void stalledRunIsDetectableByHeartbeatTimeout() throws SQLException {
        insertRun("run-3", "RUNNING");
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE run SET last_heartbeat = TIMESTAMPADD(SECOND, -600, CURRENT_TIMESTAMP) WHERE id = ?")) {
            update.setString(1, "run-3");
            update.executeUpdate();
        }

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT id FROM run WHERE status = 'RUNNING' "
                        + "AND last_heartbeat < TIMESTAMPADD(SECOND, -300, CURRENT_TIMESTAMP)")) {
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next(), "stalled run must be selected by the heartbeat timeout query");
                assertEquals("run-3", rows.getString("id"));
            }
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-4", "RUNNING");

        int first = casStatus("run-4", "RUNNING", "COMPLETED");
        int second = casStatus("run-4", "RUNNING", "FAILED");

        assertEquals(1, first, "first compare-and-swap must win");
        assertEquals(0, second, "second compare-and-swap must not overwrite the winner");

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT status FROM run WHERE id = ?")) {
            query.setString(1, "run-4");
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertEquals("COMPLETED", rows.getString("status"));
            }
        }
    }

    private void insertRun(String id, String status) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run (id, status, last_heartbeat) VALUES (?, ?, CURRENT_TIMESTAMP)")) {
            insert.setString(1, id);
            insert.setString(2, status);
            insert.executeUpdate();
        }
    }

    private void recordTransition(String runId, String stage, int attempt, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO run_stage_transition (run_id, stage, attempt, outcome, duration_ms) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setInt(3, attempt);
            insert.setString(4, outcome);
            insert.setLong(5, durationMs);
            insert.executeUpdate();
        }
    }

    private int casStatus(String runId, String expected, String next) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE run SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND status = ?")) {
            update.setString(1, next);
            update.setString(2, runId);
            update.setString(3, expected);
            return update.executeUpdate();
        }
    }

    private static java.util.List<String> migrationStatements() throws IOException {
        try (InputStream stream = RunStageTransitionSchemaTest.class
                .getClassLoader().getResourceAsStream(MIGRATION)) {
            if (stream == null) {
                throw new IOException("migration not found on classpath: " + MIGRATION);
            }
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            StringBuilder withoutComments = new StringBuilder();
            for (String line : sql.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                    continue;
                }
                withoutComments.append(line).append('\n');
            }
            java.util.List<String> statements = new java.util.ArrayList<>();
            for (String raw : withoutComments.toString().split(";")) {
                String statement = raw.trim();
                if (!statement.isEmpty()) {
                    statements.add(statement);
                }
            }
            return statements;
        }
    }
}
