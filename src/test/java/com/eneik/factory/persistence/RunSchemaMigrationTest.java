package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / stage_transition migration.
 *
 * <p>Runs the migration SQL against an in-memory H2 database in PostgreSQL
 * compatibility mode and asserts the storage-level guarantees the slice
 * depends on: atomic complete transition rows, a compare-and-swap guard on
 * (run_id, stage), and a stall-detectable run status column.
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runschema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM '" + MIGRATION + "'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        UUID runId = insertRun("RUNNING");
        insertTransition(runId, "BUILD", "SUCCEEDED", 1200L, 0);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM stage_transition")) {
            assertTrue(rs.next(), "expected one transition row");
            assertEquals(runId, rs.getObject("run_id", UUID.class));
            assertEquals("BUILD", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1200L, rs.getLong("duration_ms"));
        }
    }

    @Test
    void duplicateStageWriteForSameRunIsRejected() throws Exception {
        UUID runId = insertRun("RUNNING");
        insertTransition(runId, "BUILD", "SUCCEEDED", 1000L, 0);

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "BUILD", "FAILED", 2000L, 1),
                "unique (run_id, stage) must reject a concurrent duplicate write");
    }

    @Test
    void incompleteTransitionRowIsRejected() throws Exception {
        UUID runId = insertRun("RUNNING");

        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO stage_transition (run_id, stage, outcome, sequence_no) "
                        + "VALUES ('" + runId + "', 'TEST', 'SUCCEEDED', 0)");
            }
        }, "duration_ms is NOT NULL, so a partial transition cannot be stored");
    }

    @Test
    void failedRunRequiresStallReason() throws Exception {
        assertThrows(SQLException.class, () -> insertRun("FAILED"));

        UUID runId = insertRun("RUNNING");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE run SET status = 'FAILED', failure_reason = 'STALL_TIMEOUT' "
                    + "WHERE id = '" + runId + "' AND status = 'RUNNING'");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT failure_reason FROM run WHERE id = '" + runId + "'")) {
            assertTrue(rs.next());
            assertEquals("STALL_TIMEOUT", rs.getString("failure_reason"));
        }
    }

    private UUID insertRun(String status) throws SQLException {
        UUID runId = UUID.randomUUID();
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO run (id, status) VALUES ('" + runId + "', '" + status + "')");
        }
        return runId;
    }

    private void insertTransition(UUID runId, String stage, String outcome, long durationMs, int sequenceNo)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO stage_transition "
                    + "(run_id, stage, outcome, duration_ms, sequence_no) VALUES ('"
                    + runId + "', '" + stage + "', '" + outcome + "', " + durationMs + ", " + sequenceNo + ")");
        }
    }
}
