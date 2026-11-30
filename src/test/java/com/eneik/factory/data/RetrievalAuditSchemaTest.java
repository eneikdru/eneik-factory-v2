package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the retrieval audit schema: selections are stored with weights and
 * tie-break, degraded runs record the failed slot, filtering by run id returns
 * selections in weight order, and purging old runs cascades without breaking
 * referential integrity of newer runs.
 */
class RetrievalAuditSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "query_text TEXT NULL,"
                    + "degraded BOOLEAN NOT NULL DEFAULT FALSE,"
                    + "failed_slot_id VARCHAR(64) NULL,"
                    + "tie_break_applied VARCHAR(64) NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            st.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "slot_id VARCHAR(64) NOT NULL,"
                    + "entity_id VARCHAR(64) NULL,"
                    + "effective_weight DOUBLE NOT NULL,"
                    + "rank_position INTEGER NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)"
                    + " REFERENCES retrieval_run (run_id) ON DELETE CASCADE)");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        insertRun("run-1", false, null, "slot-id-asc");
        insertSelection("run-1", "SLOT-03", 5.0, 1);
        insertSelection("run-1", "SLOT-07", 2.5, 2);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT slot_id, effective_weight FROM retrieval_selection "
                             + "WHERE run_id = 'run-1' ORDER BY effective_weight DESC")) {
            assertTrue(rs.next());
            assertEquals("SLOT-03", rs.getString("slot_id"));
            assertEquals(5.0, rs.getDouble("effective_weight"), 1e-9);
            assertTrue(rs.next());
            assertEquals("SLOT-07", rs.getString("slot_id"));
            assertEquals(2.5, rs.getDouble("effective_weight"), 1e-9);
            assertFalse(rs.next());
        }

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT tie_break_applied FROM retrieval_run WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("slot-id-asc", rs.getString("tie_break_applied"));
        }
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        insertRun("run-2", true, "SLOT-11", null);

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertTrue(rs.getBoolean("degraded"));
            assertEquals("SLOT-11", rs.getString("failed_slot_id"));
        }
    }

    @Test
    void purgingOldRunCascadesWithoutBreakingNewerRuns() throws Exception {
        insertRun("old-run", false, null, null);
        insertSelection("old-run", "SLOT-01", 1.0, 1);
        insertRun("new-run", false, null, null);
        insertSelection("new-run", "SLOT-02", 5.0, 1);

        try (Statement st = connection.createStatement()) {
            st.executeUpdate("DELETE FROM retrieval_run WHERE run_id = 'old-run'");
        }

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'old-run'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }

        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'new-run'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    private void insertRun(String runId, boolean degraded, String failedSlot, String tieBreak)
            throws Exception {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, degraded, failed_slot_id, tie_break_applied)"
                        + " VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setBoolean(2, degraded);
            ps.setString(3, failedSlot);
            ps.setString(4, tieBreak);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, double weight, int rank)
            throws Exception {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank_position)"
                        + " VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setDouble(3, weight);
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }
}
