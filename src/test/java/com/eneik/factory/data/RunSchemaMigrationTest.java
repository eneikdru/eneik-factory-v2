package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / stage_transition persistence slice.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is the artifact under test. Each test asserts one storage-level
 * guarantee that a run-history acceptance criterion depends on.
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runschema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)));
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private long insertRun() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "INSERT INTO run (status, current_stage) VALUES ('RUNNING', 'STAGE-01')",
                    Statement.RETURN_GENERATED_KEYS);
            try (ResultSet keys = statement.getGeneratedKeys()) {
                assertTrue(keys.next(), "run insert must return a generated id");
                return keys.getLong(1);
            }
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        long runId = insertRun();
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) "
                            + "VALUES (" + runId + ", 'STAGE-01', 'SUCCEEDED', 1250)");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            assertTrue(rows.next());
            assertEquals(runId, rows.getLong("run_id"));
            assertEquals("STAGE-01", rows.getString("stage"));
            assertEquals("SUCCEEDED", rows.getString("outcome"));
            assertEquals(1250L, rows.getLong("duration_ms"));
        }
    }

    @Test
    void duplicateStageForSameRunIsRejectedByUniqueConstraint() throws Exception {
        long runId = insertRun();
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) "
                            + "VALUES (" + runId + ", 'STAGE-01', 'SUCCEEDED', 10)");
        }
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute(
                        "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) "
                                + "VALUES (" + runId + ", 'STAGE-01', 'SUCCEEDED', 20)");
            }
        }, "a second write for the same run/stage must fail rather than overwrite");
    }

    @Test
    void invalidOutcomeAndNegativeDurationAreRejected() throws Exception {
        long runId = insertRun();
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute(
                        "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) "
                                + "VALUES (" + runId + ", 'STAGE-02', 'MAYBE', 5)");
            }
        }, "outcome must be constrained to the known set");
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute(
                        "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) "
                                + "VALUES (" + runId + ", 'STAGE-03', 'SUCCEEDED', -1)");
            }
        }, "duration must not be negative");
    }

    @Test
    void conditionalStatusUpdateIsCompareAndSwap() throws Exception {
        long runId = insertRun();
        int firstUpdate;
        try (Statement statement = connection.createStatement()) {
            firstUpdate = statement.executeUpdate(
                    "UPDATE run SET status = 'COMPLETED' WHERE id = " + runId + " AND status = 'RUNNING'");
        }
        assertEquals(1, firstUpdate, "the first guarded transition must win");

        int secondUpdate;
        try (Statement statement = connection.createStatement()) {
            secondUpdate = statement.executeUpdate(
                    "UPDATE run SET status = 'FAILED', failure_reason = 'STALL' "
                            + "WHERE id = " + runId + " AND status = 'RUNNING'");
        }
        assertEquals(0, secondUpdate, "a stale guarded transition must not resurrect a finished run");
    }

    @Test
    void stallDetectionQueryFindsRunsWithoutRecentHeartbeat() throws Exception {
        long runId = insertRun();
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "UPDATE run SET last_heartbeat_at = TIMESTAMPADD(MINUTE, -30, now()) WHERE id = " + runId);
        }
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT id FROM run WHERE status = 'RUNNING' "
                             + "AND last_heartbeat_at < TIMESTAMPADD(MINUTE, -10, now())")) {
            assertTrue(rows.next(), "a run past the heartbeat timeout must be selectable as stalled");
            assertEquals(runId, rows.getLong("id"));
        }
    }
}
