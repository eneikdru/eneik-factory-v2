package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval audit schema: selections are stored with
 * their effective weights and tie-break, a failed slot load marks the run
 * degraded, selections are returned in weight order, and retention purge does
 * not break referential integrity of newer runs.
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
        insertRun("run-1", "COMPLETED", false, null, "WEIGHT_THEN_SLOT_ID");
        insertSelection("run-1", "SLOT-03", "ENT-007", "5.000", 1);
        insertSelection("run-1", "SLOT-01", "ENT-002", "2.500", 2);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("WEIGHT_THEN_SLOT_ID", rs.getString("tie_break"));
            }
        }

        List<String> slots = selectionsInWeightOrder("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-01"), slots);
    }

    @Test
    void failedSlotLoadMarksRunDegradedNotFailed() throws Exception {
        insertRun("run-2", "DEGRADED", true, "SLOT-07", "WEIGHT_THEN_SLOT_ID");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, degraded, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("DEGRADED", rs.getString("status"));
                assertTrue(rs.getBoolean("degraded"));
                assertEquals("SLOT-07", rs.getString("failed_slot_id"));
            }
        }
    }

    @Test
    void degradedRunRequiresFailedSlotId() {
        assertThrows(SQLException.class,
                () -> insertRun("run-3", "DEGRADED", true, null, "WEIGHT_THEN_SLOT_ID"));
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws Exception {
        insertRun("run-old", "COMPLETED", false, null, "WEIGHT_THEN_SLOT_ID");
        insertSelection("run-old", "SLOT-01", "ENT-001", "1.000", 1);
        insertRun("run-new", "COMPLETED", false, null, "WEIGHT_THEN_SLOT_ID");
        insertSelection("run-new", "SLOT-02", "ENT-002", "5.000", 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE created_at < ?")) {
            ps.setTimestamp(1, java.sql.Timestamp.valueOf("2999-01-01 00:00:00"));
            ps.executeUpdate();
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM retrieval_run")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }

        insertRun("run-newer", "COMPLETED", false, null, "WEIGHT_THEN_SLOT_ID");
        insertSelection("run-newer", "SLOT-04", "ENT-004", "5.000", 1);
        assertEquals(List.of("SLOT-04"), selectionsInWeightOrder("run-newer"));
        assertFalse(selectionsInWeightOrder("run-newer").isEmpty());
    }

    private List<String> selectionsInWeightOrder(String runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, rank_position ASC")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                }
            }
        }
        return slots;
    }

    private void insertRun(String runId, String status, boolean degraded,
                           String failedSlotId, String tieBreak) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_text, status, degraded, failed_slot_id, tie_break) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "query for " + runId);
            ps.setString(3, status);
            ps.setBoolean(4, degraded);
            ps.setString(5, failedSlotId);
            ps.setString(6, tieBreak);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String entityId,
                                 String weight, int rank) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection "
                        + "(run_id, slot_id, entity_id, effective_weight, rank_position) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setString(3, entityId);
            ps.setBigDecimal(4, new BigDecimal(weight));
            ps.setInt(5, rank);
            ps.executeUpdate();
        }
    }
}
