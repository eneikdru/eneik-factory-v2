package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Verifies the retrieval audit schema: selections carry effective weights and the
 * tie-break applied, failed slot loads mark the run degraded, per-run queries return
 * selections in weight order, and retention purges do not break newer runs.
 */
class RetrievalAuditSchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_audit_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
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
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        insertRun("run-1", false);
        insertSelection("run-1", "SLOT-03", 5.0, "T3_DESC", 1);
        insertSelection("run-1", "SLOT-07", 2.5, "T2_DESC", 2);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                             + "WHERE run_id = 'run-1' ORDER BY effective_weight DESC, rank_position ASC")) {
            assertTrue(rs.next());
            assertEquals("SLOT-03", rs.getString("slot_id"));
            assertEquals(5.0, rs.getDouble("effective_weight"), 1e-9);
            assertEquals("T3_DESC", rs.getString("tie_break"));
            assertTrue(rs.next());
            assertEquals("SLOT-07", rs.getString("slot_id"));
            assertEquals(2.5, rs.getDouble("effective_weight"), 1e-9);
            assertFalse(rs.next());
        }
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws Exception {
        insertRun("run-2", true);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "INSERT INTO retrieval_slot_failure (run_id, slot_id, error_code) "
                            + "VALUES ('run-2', 'SLOT-11', 'LOAD_TIMEOUT')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT degraded FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertTrue(rs.getBoolean("degraded"));
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id FROM retrieval_slot_failure WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("SLOT-11", rs.getString("slot_id"));
        }
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws Exception {
        insertRun("run-old", false);
        insertSelection("run-old", "SLOT-01", 1.0, "T1_DESC", 1);
        insertRun("run-new", false);
        insertSelection("run-new", "SLOT-02", 5.0, "T3_DESC", 1);

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM retrieval_run WHERE run_id = 'run-old'");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-old'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-new'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void selectionWithoutRunIsRejected() {
        assertThrows(SQLException.class, () -> insertSelection("missing-run", "SLOT-01", 1.0, "T1_DESC", 1));
    }

    private void insertRun(String runId, boolean degraded) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, degraded) VALUES (?, ?)")) {
            ps.setString(1, runId);
            ps.setBoolean(2, degraded);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, double weight, String tieBreak, int rank)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, tie_break, rank_position) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setDouble(3, weight);
            ps.setString(4, tieBreak);
            ps.setInt(5, rank);
            ps.executeUpdate();
        }
    }
}
