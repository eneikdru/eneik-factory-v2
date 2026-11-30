package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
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
 * Verifies the retrieval audit schema: selections stored with effective weights and
 * tie-break, degraded runs recorded rather than failed, weight-ordered reads per run,
 * and retention purge that preserves referential integrity of newer runs.
 */
class RetrievalAuditSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223429786__create_retrieval_audit_schema.sql'");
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
        insertRun("run-1", "COMPLETED", null, "EFFECTIVE_WEIGHT_DESC");
        insertSelection("run-1", "SLOT-03", "ENT-007", "5.000", 0);
        insertSelection("run-1", "SLOT-01", "ENT-002", "2.500", 1);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT tie_break FROM retrieval_run WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("EFFECTIVE_WEIGHT_DESC", rs.getString("tie_break"));
        }

        List<String> slots = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT slot_id FROM retrieval_selection WHERE run_id = 'run-1' "
                     + "ORDER BY effective_weight DESC, slot_id ASC")) {
            while (rs.next()) {
                slots.add(rs.getString("slot_id"));
            }
        }
        assertEquals(List.of("SLOT-03", "SLOT-01"), slots);
    }

    @Test
    void degradedRunRecordsFailedSlot() throws SQLException {
        insertRun("run-2", "DEGRADED", "SLOT-07", "SLOT_ID_ASC");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("DEGRADED", rs.getString("status"));
            assertEquals("SLOT-07", rs.getString("failed_slot_id"));
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(SQLException.class, () -> insertRun("run-3", "DEGRADED", null, "SLOT_ID_ASC"));
    }

    @Test
    void retentionPurgePreservesNewerRuns() throws SQLException {
        insertRun("old-run", "COMPLETED", null, "EFFECTIVE_WEIGHT_DESC");
        insertSelection("old-run", "SLOT-01", "ENT-001", "1.000", 0);
        insertRun("new-run", "COMPLETED", null, "EFFECTIVE_WEIGHT_DESC");
        insertSelection("new-run", "SLOT-02", "ENT-002", "5.000", 0);

        try (Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM retrieval_selection WHERE run_id = 'old-run'");
            statement.execute("DELETE FROM retrieval_run WHERE run_id = 'old-run'");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT COUNT(*) AS c FROM retrieval_selection WHERE run_id = 'new-run'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("c"));
        }
    }

    @Test
    void selectionRequiresExistingRun() {
        assertThrows(SQLException.class,
            () -> insertSelection("missing-run", "SLOT-01", "ENT-001", "1.000", 0));
    }

    private void insertRun(String runId, String status, String failedSlotId, String tieBreak)
            throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_id, query_text, status, failed_slot_id, tie_break) "
            + "VALUES ('" + runId + "', 'q', '" + status + "', "
            + (failedSlotId == null ? "NULL" : "'" + failedSlotId + "'")
            + ", '" + tieBreak + "')";
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private void insertSelection(String runId, String slotId, String entityId, String weight, int rank)
            throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
            + "(run_id, slot_id, entity_id, effective_weight, rank_position) VALUES ('"
            + runId + "', '" + slotId + "', '" + entityId + "', "
            + new BigDecimal(weight).toPlainString() + ", " + rank + ")";
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }
}
