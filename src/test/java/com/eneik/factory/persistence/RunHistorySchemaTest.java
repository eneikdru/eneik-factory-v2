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
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run/stage-transition history schema without depending on the
 * Flyway Java API: the migration SQL is loaded from the classpath and applied
 * to an in-memory H2 database, then the invariants the slice relies on are
 * asserted directly.
 */
class RunHistorySchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223431345__run_and_stage_transition_history.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runhistory;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        for (String sql : loadMigrationStatements()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private String[] loadMigrationStatements() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertTrue(in != null, "migration file must be on the test classpath: " + MIGRATION);
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            StringBuilder withoutComments = new StringBuilder();
            for (String line : raw.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("--")) {
                    continue;
                }
                withoutComments.append(line).append('\n');
            }
            return withoutComments.toString().split(";");
        }
    }

    private void insertRun(String runId, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run_history (run_id, status) VALUES (?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, int sequence, String stage, String outcome, long duration)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run_stage_transition "
                        + "(run_id, stage_sequence, stage_name, outcome, duration_millis) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setInt(2, sequence);
            ps.setString(3, stage);
            ps.setString(4, outcome);
            ps.setLong(5, duration);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", 1, "INGEST", "SUCCEEDED", 1200L);

        try (Statement statement = connection.createStatement();
             var rs = statement.executeQuery(
                     "SELECT run_id, stage_name, outcome, duration_millis "
                             + "FROM run_stage_transition WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("INGEST", rs.getString("stage_name"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1200L, rs.getLong("duration_millis"));
        }
    }

    @Test
    void duplicateStageSequenceIsRejectedSoNoCompletedStageIsRepeated() throws SQLException {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", 1, "INGEST", "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition("run-2", 1, "INGEST", "SUCCEEDED", 10L));
    }

    @Test
    void transitionForUnknownRunIsRejectedByForeignKey() {
        assertThrows(SQLException.class,
                () -> insertTransition("missing-run", 1, "INGEST", "SUCCEEDED", 10L));
    }

    @Test
    void stallIsRecordableAsFailureWithReason() throws SQLException {
        insertRun("run-3", "RUNNING");
        insertTransition("run-3", 1, "BUILD", "STALLED", 60000L);

        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run_history SET status = ?, failure_reason = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ? AND version = ?")) {
            ps.setString(1, "STALLED");
            ps.setString(2, "no heartbeat beyond timeout");
            ps.setString(3, "run-3");
            ps.setString(4, "RUNNING");
            ps.setLong(5, 0L);
            assertEquals(1, ps.executeUpdate());
        }

        try (Statement statement = connection.createStatement();
             var rs = statement.executeQuery(
                     "SELECT status, failure_reason, version FROM run_history WHERE run_id = 'run-3'")) {
            assertTrue(rs.next());
            assertEquals("STALLED", rs.getString("status"));
            assertEquals("no heartbeat beyond timeout", rs.getString("failure_reason"));
            assertEquals(1L, rs.getLong("version"));
        }
    }

    @Test
    void compareAndSwapPreventsLostUpdateOnConcurrentWrites() throws SQLException {
        insertRun("run-4", "RUNNING");

        int first = casUpdate("run-4", "RUNNING", 0L, "COMPLETED");
        int second = casUpdate("run-4", "RUNNING", 0L, "FAILED");

        assertEquals(1, first, "first CAS must win");
        assertEquals(0, second, "second CAS on a stale version must be a no-op");

        try (Statement statement = connection.createStatement();
             var rs = statement.executeQuery(
                     "SELECT status, version FROM run_history WHERE run_id = 'run-4'")) {
            assertTrue(rs.next());
            assertEquals("COMPLETED", rs.getString("status"));
            assertEquals(1L, rs.getLong("version"));
        }
    }

    private int casUpdate(String runId, String expectedStatus, long expectedVersion, String newStatus)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run_history SET status = ?, version = version + 1 "
                        + "WHERE run_id = ? AND status = ? AND version = ?")) {
            ps.setString(1, newStatus);
            ps.setString(2, runId);
            ps.setString(3, expectedStatus);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate();
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws SQLException {
        insertRun("run-5", "RUNNING");
        assertThrows(SQLException.class,
                () -> insertTransition("run-5", 1, "INGEST", "MAYBE", 10L));
    }
}
