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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the run / stage-transition history migration.
 *
 * <p>Verifies the acceptance criteria that are expressible at the storage layer:
 * a transition row carries run id, stage, outcome and duration in one atomic
 * insert; the unique key on (run_id, stage, attempt) makes a duplicate write
 * fail instead of silently overwriting (compare-and-swap precondition); and the
 * outcome check constraint rejects unknown states.
 */
class RunTransitionSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_schema;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/"
                    + "V20261129223431345__create_run_and_stage_transition.sql'");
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
    void transitionRecordIsStoredWithRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1");
        insertTransition("run-1", "BUILD", 1, "SUCCEEDED", 1234L);

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM stage_transition WHERE run_id = ?")) {
            query.setString(1, "run-1");
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next(), "transition row must exist");
                assertEquals("run-1", result.getString("run_id"));
                assertEquals("BUILD", result.getString("stage"));
                assertEquals("SUCCEEDED", result.getString("outcome"));
                assertEquals(1234L, result.getLong("duration_ms"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejectedInsteadOfOverwriting() throws SQLException {
        insertRun("run-2");
        insertTransition("run-2", "TEST", 1, "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-2", "TEST", 1, "FAILED", 20L),
                "unique (run_id, stage, attempt) must reject a second write for the same attempt");
    }

    @Test
    void unknownOutcomeIsRejectedByCheckConstraint() throws SQLException {
        insertRun("run-3");
        assertThrows(SQLException.class,
                () -> insertTransition("run-3", "DEPLOY", 1, "MAYBE", 5L));
    }

    @Test
    void negativeDurationIsRejectedByCheckConstraint() throws SQLException {
        insertRun("run-4");
        assertThrows(SQLException.class,
                () -> insertTransition("run-4", "DEPLOY", 1, "SUCCEEDED", -1L));
    }

    private void insertRun(String runId) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status) VALUES (?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, "RUNNING");
            insert.executeUpdate();
        }
    }

    private void insertTransition(
            String runId, String stage, int attempt, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_ms) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            insert.setString(1, runId);
            insert.setString(2, stage);
            insert.setInt(3, attempt);
            insert.setString(4, outcome);
            insert.setLong(5, durationMs);
            insert.executeUpdate();
        }
    }
}
