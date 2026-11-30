package com.eneik.factory.data;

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
 * Focused verification of the retrieval-decision audit schema.
 *
 * <p>Runs the migration against an in-memory H2 database in MySQL compatibility
 * mode and asserts the acceptance-criteria contract: selections carry slot id,
 * effective weight and tie-break; a degraded run records the failed slot id;
 * selections for a run are retrievable in weight order; and purging an old run
 * cascades its selections without touching newer runs.</p>
 */
class RetrievalDecisionAuditMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223429786__create_retrieval_decision_audit.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            for (String ddl : loadMigrationStatements()) {
                statement.execute(ddl);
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
        insertRun("run-1", false, null);
        insertSelection("run-1", "SLOT-03", "5.000", "T3_PRIORITY", 1);
        insertSelection("run-1", "SLOT-07", "2.500", "T2_PRIORITY", 2);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                             + "WHERE run_id = 'run-1' "
                             + "ORDER BY effective_weight DESC, rank_position ASC")) {
            assertTrue(rs.next());
            assertEquals("SLOT-03", rs.getString("slot_id"));
            assertEquals(0, new java.math.BigDecimal("5.000")
                    .compareTo(rs.getBigDecimal("effective_weight")));
            assertEquals("T3_PRIORITY", rs.getString("tie_break"));

            assertTrue(rs.next());
            assertEquals("SLOT-07", rs.getString("slot_id"));
            assertEquals(0, new java.math.BigDecimal("2.500")
                    .compareTo(rs.getBigDecimal("effective_weight")));
            assertEquals("T2_PRIORITY", rs.getString("tie_break"));

            assertTrue(!rs.next(), "expected exactly two selections for run-1");
        }
    }

    @Test
    void degradedRunRecordsFailedSlotId() throws SQLException {
        insertRun("run-2", true, "SLOT-11");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertTrue(rs.getBoolean("degraded"));
            assertEquals("SLOT-11", rs.getString("failed_slot_id"));
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() throws SQLException {
        SQLException thrown = null;
        try {
            insertRun("run-3", true, null);
        } catch (SQLException e) {
            thrown = e;
        }
        assertNotNull(thrown, "degraded run without failed slot id must violate the check constraint");
    }

    @Test
    void purgingOldRunCascadesSelectionsWithoutBreakingNewerRuns() throws SQLException {
        insertRun("run-old", false, null);
        insertSelection("run-old", "SLOT-01", "1.000", "T1_FLOOR", 1);
        insertRun("run-new", false, null);
        insertSelection("run-new", "SLOT-02", "5.000", "T3_PRIORITY", 1);

        try (Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM retrieval_run WHERE run_id = 'run-old'");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-old'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1), "old run selections must be purged by cascade");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-new'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1), "newer run selections must survive the purge");
        }
    }

    private void insertRun(String runId, boolean degraded, String failedSlotId) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, degraded, failed_slot_id) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "0".repeat(64));
            ps.setBoolean(3, degraded);
            ps.setString(4, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String weight,
                                 String tieBreak, int rank) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection "
                        + "(run_id, slot_id, effective_weight, tie_break, rank_position) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, new java.math.BigDecimal(weight));
            ps.setString(4, tieBreak);
            ps.setInt(5, rank);
            ps.executeUpdate();
        }
    }

    private static java.util.List<String> loadMigrationStatements() throws IOException {
        try (InputStream in = RetrievalDecisionAuditMigrationTest.class
                .getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            java.util.List<String> statements = new java.util.ArrayList<>();
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statements.add(trimmed);
            }
            return statements;
        }
    }
}
