package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run / stage-transition schema by executing the migration SQL
 * directly against an in-memory H2 database. No Flyway API dependency is used,
 * so the test compiles and runs with the project's existing test classpath.
 */
class RunSchemaMigrationTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql");

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:run_schema;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String part : sql.split(";")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    @Test
    void migrationCreatesBothTables() throws SQLException {
        assertTrue(tableExists("FACTORY_RUN"));
        assertTrue(tableExists("FACTORY_STAGE_TRANSITION"));
    }

    @Test
    void transitionIsStoredWithRunStageOutcomeAndDuration() throws SQLException {
        insertRun("run-1");
        insertTransition("run-1", "build", "SUCCEEDED", 1200L);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT run_id, stage, outcome, duration_ms FROM factory_stage_transition WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("run-1", rs.getString("run_id"));
                assertEquals("build", rs.getString("stage"));
                assertEquals("SUCCEEDED", rs.getString("outcome"));
                assertEquals(1200L, rs.getLong("duration_ms"));
            }
        }
    }

    @Test
    void duplicateStageForSameRunIsRejected() throws SQLException {
        insertRun("run-2");
        insertTransition("run-2", "test", "SUCCEEDED", 10L);
        assertThrows(SQLException.class, () -> insertTransition("run-2", "test", "SUCCEEDED", 20L));
    }

    @Test
    void compareAndSwapPreventsLostUpdate() throws SQLException {
        insertRun("run-3");

        int first = casUpdate("run-3", 0L, "test");
        assertEquals(1, first);

        int stale = casUpdate("run-3", 0L, "deploy");
        assertEquals(0, stale);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT current_stage, version FROM factory_run WHERE id = ?")) {
            ps.setString(1, "run-3");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("test", rs.getString("current_stage"));
                assertEquals(1L, rs.getLong("version"));
            }
        }
    }

    @Test
    void stalledRunCanBeMarkedFailedWithReason() throws SQLException {
        insertRun("run-4");
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE factory_run SET status = ?, failure_reason = ?, version = version + 1 "
                        + "WHERE id = ? AND status = ?")) {
            ps.setString(1, "FAILED");
            ps.setString(2, "stall: no heartbeat beyond timeout");
            ps.setString(3, "run-4");
            ps.setString(4, "RUNNING");
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, failure_reason FROM factory_run WHERE id = ?")) {
            ps.setString(1, "run-4");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("FAILED", rs.getString("status"));
                assertTrue(rs.getString("failure_reason").startsWith("stall"));
            }
        }
    }

    private boolean tableExists(String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1) > 0;
            }
        }
    }

    private void insertRun(String id) throws SQLException {
        Timestamp now = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO factory_run (id, status, current_stage, version, last_heartbeat, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, id);
            ps.setString(2, "RUNNING");
            ps.setString(3, null);
            ps.setLong(4, 0L);
            ps.setTimestamp(5, now);
            ps.setTimestamp(6, now);
            ps.setTimestamp(7, now);
            ps.executeUpdate();
        }
    }

    private void insertTransition(String runId, String stage, String outcome, long durationMs) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO factory_stage_transition (run_id, stage, outcome, duration_ms, recorded_at) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, stage);
            ps.setString(3, outcome);
            ps.setLong(4, durationMs);
            ps.setTimestamp(5, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            ps.executeUpdate();
        }
    }

    private int casUpdate(String runId, long expectedVersion, String nextStage) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE factory_run SET current_stage = ?, version = version + 1 "
                        + "WHERE id = ? AND version = ?")) {
            ps.setString(1, nextStage);
            ps.setString(2, runId);
            ps.setLong(3, expectedVersion);
            return ps.executeUpdate();
        }
    }
}
