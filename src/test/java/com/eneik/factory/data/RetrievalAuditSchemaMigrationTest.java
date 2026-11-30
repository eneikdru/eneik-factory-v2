package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Focused verification of the retrieval audit schema: selection persistence,
 * degraded-run recording, weight-ordered reads per run, and retention purge
 * that keeps newer runs referentially intact.
 */
class RetrievalAuditSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit_" + System.nanoTime()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "query_text TEXT NOT NULL,"
                    + "tie_break_applied VARCHAR(64) NOT NULL,"
                    + "degraded BOOLEAN NOT NULL DEFAULT FALSE,"
                    + "failed_slot_id VARCHAR(32),"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT ck_retrieval_run_degraded_failed_slot CHECK ("
                    + "(degraded = FALSE AND failed_slot_id IS NULL) OR "
                    + "(degraded = TRUE AND failed_slot_id IS NOT NULL)))");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "slot_id VARCHAR(32) NOT NULL,"
                    + "entity_code VARCHAR(32) NOT NULL,"
                    + "effective_weight DECIMAL(6,3) NOT NULL,"
                    + "rank_position INTEGER NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE,"
                    + "CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),"
                    + "CONSTRAINT ck_retrieval_selection_weight_positive CHECK (effective_weight > 0),"
                    + "CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws SQLException {
        insertRun("run-1", "tie-break:recency", false, null);
        insertSelection("run-1", "SLOT-03", "ENT-007", new BigDecimal("5.000"), 1);
        insertSelection("run-1", "SLOT-01", "ENT-002", new BigDecimal("2.500"), 2);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break_applied FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("tie-break:recency", rs.getString(1));
            }
        }

        List<String> slots = selectSlotsInWeightOrder("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-01"), slots);
    }

    @Test
    void degradedRunRecordsFailedSlot() throws SQLException {
        insertRun("run-2", "tie-break:weight", true, "SLOT-07");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertTrue(rs.getBoolean(1));
                assertEquals("SLOT-07", rs.getString(2));
            }
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(SQLException.class, () -> insertRun("run-3", "tie-break:weight", true, null));
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws SQLException {
        insertRun("old-run", "tie-break:recency", false, null);
        insertSelection("old-run", "SLOT-00", "ENT-001", new BigDecimal("1.000"), 1);
        insertRun("new-run", "tie-break:recency", false, null);
        insertSelection("new-run", "SLOT-02", "ENT-004", new BigDecimal("5.000"), 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "old-run");
            assertEquals(1, ps.executeUpdate());
        }

        assertEquals(List.of("SLOT-02"), selectSlotsInWeightOrder("new-run"));
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setString(1, "old-run");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        }
    }

    private void insertRun(String runId, String tieBreak, boolean degraded, String failedSlot)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_text, tie_break_applied, degraded, failed_slot_id) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "query for " + runId);
            ps.setString(3, tieBreak);
            ps.setBoolean(4, degraded);
            ps.setString(5, failedSlot);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String entityCode,
            BigDecimal weight, int rank) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, entity_code, effective_weight, rank_position) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setString(3, entityCode);
            ps.setBigDecimal(4, weight);
            ps.setInt(5, rank);
            ps.executeUpdate();
        }
    }

    private List<String> selectSlotsInWeightOrder(String runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, rank_position ASC")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString(1));
                }
            }
        }
        return slots;
    }
}