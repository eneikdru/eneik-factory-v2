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
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run / run_stage_transition migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the exact migration file shipped in src/main/resources/db/migration so
 * the assertions exercise the real DDL rather than a hand-copied duplicate.
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        try (var in = getClass().getClassLoader().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertTrue(in != null, "migration resource must exist: " + MIGRATION_RESOURCE);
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

    private void insertRun(String id, String status) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run (id, status, current_stage, last_heartbeat, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?)")) {
            Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
            ps.setString(1, id);
            ps.setString(2, status);
            ps.setString(3, "STAGE_A");
            ps.setTimestamp(4, now);
            ps.setTimestamp(5, now);
            ps.setTimestamp(6, now);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long durationMs)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO run_stage_transition (run_id, stage, outcome, duration_ms, recorded_at)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, durationMs);
            ps.setTimestamp(5, Timestamp.from(Instant.parse("2026-01-01T00:00:01Z")));
            ps.executeUpdate();
        }
    }

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() throws Exception {
        insertRun("run-1", "RUNNING");
        insertTransition("run-1", "STAGE_A", "SUCCEEDED", 1234L);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT run_id, stage, outcome, duration_ms FROM run_stage_transition")) {
            assertTrue(rs.next());
            assertEquals("run-1", rs.getString("run_id"));
            assertEquals("STAGE_A", rs.getString("stage"));
            assertEquals("SUCCEEDED", rs.getString("outcome"));
            assertEquals(1234L, rs.getLong("duration_ms"));
        }
    }

    @Test
    void duplicateStageForSameRunIsRejectedByUniqueConstraint() throws Exception {
        insertRun("run-2", "RUNNING");
        insertTransition("run-2", "STAGE_A", "SUCCEEDED", 10L);

        SQLException ex = assertThrows(SQLException.class,
                () -> insertTransition("run-2", "STAGE_A", "SUCCEEDED", 20L));
        assertTrue(ex.getMessage().toLowerCase().contains("unique")
                        || ex.getSQLState() != null,
                "duplicate (run_id, stage) must violate the unique constraint");
    }

    @Test
    void transitionForUnknownRunIsRejectedByForeignKey() {
        assertThrows(SQLException.class,
                () -> insertTransition("missing-run", "STAGE_A", "SUCCEEDED", 5L));
    }

    @Test
    void invalidOutcomeIsRejectedByCheckConstraint() throws Exception {
        insertRun("run-3", "RUNNING");
        assertThrows(SQLException.class,
                () -> insertTransition("run-3", "STAGE_A", "MAYBE", 5L));
    }

    @Test
    void negativeDurationIsRejectedByCheckConstraint() throws Exception {
        insertRun("run-4", "RUNNING");
        assertThrows(SQLException.class,
                () -> insertTransition("run-4", "STAGE_A", "SUCCEEDED", -1L));
    }

    @Test
    void invalidRunStatusIsRejectedByCheckConstraint() {
        assertThrows(SQLException.class, () -> insertRun("run-5", "BOGUS"));
    }
}
