package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Contract test for the retrieval telemetry schema.
 *
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL mode and
 * asserts the acceptance-criteria-relevant behaviour: selections are stored with
 * effective weights and tie-break, degraded runs record the failed slot id, and
 * purging an old run cascades to its selections without touching newer runs.
 */
class RetrievalSchemaMigrationContractTest {

    private static final String MIGRATION =
            "db/migration/V20261129223429786__create_retrieval_run_and_selection.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            for (String sql : loadMigrationStatements()) {
                statement.execute(sql);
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
    void storesSelectionsWithWeightsAndTieBreak() throws SQLException {
        long runPk = insertRun("run-1", false, null);
        insertSelection(runPk, "SLOT-03", "5.0000", 1, "higher_effective_weight");
        insertSelection(runPk, "SLOT-07", "2.5000", 2, "higher_effective_weight");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                             + "WHERE retrieval_run_id = " + runPk
                             + " ORDER BY effective_weight DESC, rank_position ASC")) {
            assertTrue(rs.next());
            assertEquals("SLOT-03", rs.getString("slot_id"));
            assertEquals(0, new java.math.BigDecimal("5.0000")
                    .compareTo(rs.getBigDecimal("effective_weight")));
            assertEquals("higher_effective_weight", rs.getString("tie_break"));
            assertTrue(rs.next());
            assertEquals("SLOT-07", rs.getString("slot_id"));
        }
    }

    @Test
    void degradedRunRecordsFailedSlotId() throws SQLException {
        long runPk = insertRun("run-degraded", true, "SLOT-11");
        assertNotNull(runPk);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT degraded, failed_slot_id FROM retrieval_run WHERE id = " + runPk)) {
            assertTrue(rs.next());
            assertTrue(rs.getBoolean("degraded"));
            assertEquals("SLOT-11", rs.getString("failed_slot_id"));
        }
    }

    @Test
    void purgingOldRunCascadesWithoutBreakingNewerRuns() throws SQLException {
        long oldRun = insertRun("run-old", false, null);
        insertSelection(oldRun, "SLOT-01", "1.0000", 1, "higher_effective_weight");
        long newRun = insertRun("run-new", false, null);
        insertSelection(newRun, "SLOT-02", "5.0000", 1, "higher_effective_weight");

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM retrieval_run WHERE id = " + oldRun);
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE retrieval_run_id = " + newRun)) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE retrieval_run_id = " + oldRun)) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }

    private long insertRun(String runId, boolean degraded, String failedSlotId) throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_id, query_text, degraded, failed_slot_id) VALUES ("
                + "'" + runId + "', 'query', " + degraded + ", "
                + (failedSlotId == null ? "NULL" : "'" + failedSlotId + "'")
                + ")";
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql, Statement.RETURN_GENERATED_KEYS);
            try (ResultSet keys = statement.getGeneratedKeys()) {
                assertTrue(keys.next());
                return keys.getLong(1);
            }
        }
    }

    private void insertSelection(long runPk, String slotId, String weight, int rank, String tieBreak)
            throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(retrieval_run_id, slot_id, effective_weight, rank_position, tie_break) VALUES ("
                + runPk + ", '" + slotId + "', " + weight + ", " + rank + ", '" + tieBreak + "')";
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private java.util.List<String> loadMigrationStatements() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must exist: " + MIGRATION);
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            java.util.List<String> statements = new java.util.ArrayList<>();
            StringBuilder current = new StringBuilder();
            for (String line : script.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                    continue;
                }
                current.append(line).append('\n');
                if (trimmed.endsWith(";")) {
                    statements.add(current.toString());
                    current.setLength(0);
                }
            }
            return statements;
        }
    }
}
