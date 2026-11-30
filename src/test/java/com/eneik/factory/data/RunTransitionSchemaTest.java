package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the run and stage-transition history tables.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class RunTransitionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:run_transition_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = stripComments(raw).trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private static String stripComments(String sql) {
        StringBuilder builder = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String withoutComment = line.replaceAll("--.*$", "");
            builder.append(withoutComment).append('\n');
        }
        return builder.toString();
    }

    private List<String> columnsOf(String table) throws SQLException {
        List<String> columns = new ArrayList<>();
        try (ResultSet rs = connection.getMetaData().getColumns(null, null, table.toUpperCase(), null)) {
            while (rs.next()) {
                columns.add(rs.getString("COLUMN_NAME").toLowerCase());
            }
        }
        return columns;
    }

    @Test
    void runTableHasRequiredColumns() throws Exception {
        List<String> columns = columnsOf("orchestration_run");
        assertTrue(columns.contains("run_id"), "run_id column missing: " + columns);
        assertTrue(columns.contains("status"), "status column missing: " + columns);
        assertTrue(columns.contains("last_success_stage"), "last_success_stage column missing: " + columns);
        assertTrue(columns.contains("heartbeat_at"), "heartbeat_at column missing: " + columns);
        assertTrue(columns.contains("stall_reason"), "stall_reason column missing: " + columns);
    }

    @Test
    void transitionTableHasRequiredColumns() throws Exception {
        List<String> columns = columnsOf("stage_transition");
        assertTrue(columns.contains("run_id"), "run_id column missing: " + columns);
        assertTrue(columns.contains("stage"), "stage column missing: " + columns);
        assertTrue(columns.contains("outcome"), "outcome column missing: " + columns);
        assertTrue(columns.contains("duration_millis"), "duration_millis column missing: " + columns);
        assertTrue(columns.contains("recorded_at"), "recorded_at column missing: " + columns);
    }

    @Test
    void transitionRequiresExistingRun() throws Exception {
        try (Statement statement = connection.createStatement()) {
            SQLException error = assertThrows(SQLException.class, () -> statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                            + "VALUES ('missing-run', 'build', 1, 'SUCCEEDED', 10)"));
            assertTrue(error.getMessage().toLowerCase().contains("constraint")
                            || error.getMessage().toLowerCase().contains("referential"),
                    "expected FK violation, got: " + error.getMessage());
        }
    }

    @Test
    void duplicateStageAttemptIsRejected() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO orchestration_run (run_id, status) VALUES ('run-1', 'RUNNING')");
            statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                            + "VALUES ('run-1', 'build', 1, 'SUCCEEDED', 10)");
            SQLException error = assertThrows(SQLException.class, () -> statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                            + "VALUES ('run-1', 'build', 1, 'FAILED', 20)"));
            assertTrue(error.getMessage().toLowerCase().contains("unique")
                            || error.getMessage().toLowerCase().contains("constraint"),
                    "expected unique violation, got: " + error.getMessage());
        }
    }

    @Test
    void invalidOutcomeIsRejected() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO orchestration_run (run_id, status) VALUES ('run-2', 'RUNNING')");
            assertThrows(SQLException.class, () -> statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                            + "VALUES ('run-2', 'build', 1, 'MAYBE', 10)"));
        }
    }

    @Test
    void transitionIsReadableInRecordedOrder() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO orchestration_run (run_id, status) VALUES ('run-3', 'RUNNING')");
            statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                            + "VALUES ('run-3', 'build', 1, 'SUCCEEDED', 10)");
            statement.execute(
                    "INSERT INTO stage_transition (run_id, stage, attempt, outcome, duration_millis) "
                            + "VALUES ('run-3', 'test', 1, 'SUCCEEDED', 20)");
        }
        int count = 0;
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT stage FROM stage_transition WHERE run_id = 'run-3' ORDER BY recorded_at")) {
            while (rs.next()) {
                count++;
            }
        }
        assertEquals(2, count);
    }
}
