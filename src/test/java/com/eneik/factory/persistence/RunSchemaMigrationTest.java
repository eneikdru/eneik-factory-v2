package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Focused schema verification for the run / stage_transition migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it. The migration
 * is loaded from the classpath resource path used by Flyway.</p>
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:runschema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql;
        try (var in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertTrue(in != null, "migration resource must exist: " + MIGRATION);
            sql = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty()) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private void insertRun(UUID runId, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (id, status) VALUES (?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, status);
            ps.executeUpdate();
        }
    }

    private void insertTransition(UUID runId, String stage, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO stage_transition (run_id, stage, outcome, duration_ms) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, durationMs);
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(runId, "BUILD", "SUCCEEDED", 1234L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM stage_transition WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "transition row must be present");
                assertEquals(runId, rs.getObject("run_id", UUID.class));
                assertEquals("BUILD", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1234L, rs.getLong("duration_ms"));
            }
        }
    }

    @Test
    void completedStageCannotBeRecordedSuccessfulTwice() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(runId, "BUILD", "SUCCEEDED", 10L);

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "BUILD", "SUCCEEDED", 20L),
                "a completed stage must not be repeatable after a crash-resume");
    }

    @Test
    void failedAttemptThenSuccessIsAllowed() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        insertTransition(runId, "BUILD", "FAILED", 10L);
        insertTransition(runId, "BUILD", "SUCCEEDED", 20L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM stage_transition WHERE run_id = ? AND stage = ?")) {
            ps.setObject(1, runId);
            ps.setString(2, "BUILD");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1));
            }
        }
    }

    @Test
    void compareAndSwapOnRunVersionPreventsLostUpdate() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        int first = casUpdate(runId, 0L, "RUNNING", "FAILED");
        int stale = casUpdate(runId, 0L, "RUNNING", "SUCCEEDED");

        assertEquals(1, first, "first CAS from version 0 must win");
        assertEquals(0, stale, "stale CAS must not overwrite the newer state");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, version FROM run WHERE id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("FAILED", rs.getString("status"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    private int casUpdate(UUID runId, long expectedVersion, String expectedStatus, String newStatus)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE run SET status = ?, version = version + 1, updated_at = now() "
                        + "WHERE id = ? AND version = ? AND status = ?")) {
            ps.setString(1, newStatus);
            ps.setObject(2, runId);
            ps.setLong(3, expectedVersion);
            ps.setString(4, expectedStatus);
            return ps.executeUpdate();
        }
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "BUILD", "NOT_A_REAL_OUTCOME", 1L));
    }

    @Test
    void negativeDurationIsRejectedByCheckConstraint() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        assertThrows(SQLException.class,
                () -> insertTransition(runId, "BUILD", "SUCCEEDED", -1L));
    }
}
