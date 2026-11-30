package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the run and stage-transition history migration.
 * Uses an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration DDL is exercised without external infrastructure.
 */
class RunStageTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_stage_transition_" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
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
        String sql = new String(
                java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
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

    private void insertRun(String runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO orchestration_run (run_id, status) VALUES (?, 'RUNNING')")) {
            ps.setString(1, runId);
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
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        String runId = "run-atomic-write";
        insertRun(runId);
        insertTransition(runId, "STAGE-01", 1, "SUCCEEDED", 1234L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_millis FROM stage_transition WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "transition row must exist");
                assertEquals(runId, rs.getString("run_id"));
                assertEquals("STAGE-01", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1234L, rs.getLong("duration_millis"));
            }
        }
    }

    @Test
    void duplicateStageAttemptIsRejectedByUniqueConstraint() throws Exception {
        String runId = "run-cas";
        insertRun(runId);
        insertTransition(runId, "STAGE-02", 1, "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "STAGE-02", 1, "SUCCEEDED", 10L),
                "unique (run_id, stage, attempt) must prevent a lost update");
    }

    @Test
    void runRowCarriesVersionAndStallReasonColumns() throws Exception {
        String runId = "run-stall";
        insertRun(runId);

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE orchestration_run SET status = 'STALLED', stall_reason = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = 'RUNNING'")) {
            ps.setString(1, "no heartbeat beyond timeout");
            ps.setString(2, runId);
            assertEquals(1, ps.executeUpdate(), "guarded update must affect exactly one row");
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, stall_reason, version FROM orchestration_run WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("STALLED", rs.getString("status"));
                assertEquals("no heartbeat beyond timeout", rs.getString("stall_reason"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    @Test
    void transitionRequiresExistingRun() throws Exception {
        assertThrows(SQLException.class,
                () -> insertTransition("missing-run", "STAGE-03", 1, "SUCCEEDED", 5L),
                "foreign key must reject orphan transitions");
    }

    @Test
    void invalidOutcomeIsRejected() throws Exception {
        String runId = "run-check";
        insertRun(runId);
        assertThrows(SQLException.class,
                () -> insertTransition(runId, "STAGE-04", 1, "BOGUS", 5L),
                "outcome check constraint must reject unknown values");
    }
}
