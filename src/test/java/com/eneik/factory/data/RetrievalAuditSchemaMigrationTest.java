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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval audit schema: a completed run stores
 * selections with effective weights and tie-break, a failed slot load marks the
 * run degraded, weight-ordered reads by run id work, and retention purge of old
 * runs does not break referential integrity of newer runs.
 */
class RetrievalAuditSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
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
    void completedRunStoresSelectionsWithWeightsAndTieBreak() throws SQLException {
        insertRun("run-1", "COMPLETED", null, Instant.parse("2026-11-29T10:00:00Z"));
        insertSelection("run-1", "SLOT-03", new BigDecimal("5.000"), "HIGHER_TIER", 1);
        insertSelection("run-1", "SLOT-07", new BigDecimal("2.500"), "HIGHER_TIER", 2);

        List<String> slots = selectSlotsInWeightOrder("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-07"), slots);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT effective_weight, tie_break FROM retrieval_selection WHERE run_id = ? AND slot_id = ?")) {
            ps.setString(1, "run-1");
            ps.setString(2, "SLOT-03");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, new BigDecimal("5.000").compareTo(rs.getBigDecimal("effective_weight")));
                assertEquals("HIGHER_TIER", rs.getString("tie_break"));
            }
        }
    }

    @Test
    void failedSlotLoadMarksRunDegradedNotFailed() throws SQLException {
        insertRun("run-2", "DEGRADED", "SLOT-11", Instant.parse("2026-11-29T10:05:00Z"));
        insertSelection("run-2", "SLOT-01", new BigDecimal("1.000"), "LOWER_TIER", 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("DEGRADED", rs.getString("status"));
                assertEquals("SLOT-11", rs.getString("failed_slot_id"));
            }
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(SQLException.class,
                () -> insertRun("run-3", "DEGRADED", null, Instant.parse("2026-11-29T10:10:00Z")));
    }

    @Test
    void retentionPurgeOfOldRunsKeepsNewerRunsIntact() throws SQLException {
        insertRun("old-run", "COMPLETED", null, Instant.parse("2026-01-01T00:00:00Z"));
        insertSelection("old-run", "SLOT-02", new BigDecimal("2.500"), "HIGHER_TIER", 1);
        insertRun("new-run", "COMPLETED", null, Instant.parse("2026-11-29T10:15:00Z"));
        insertSelection("new-run", "SLOT-05", new BigDecimal("5.000"), "HIGHER_TIER", 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE created_at < ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-06-01T00:00:00Z")));
            assertEquals(1, ps.executeUpdate());
        }

        assertEquals(List.of(), selectSlotsInWeightOrder("old-run"));
        assertEquals(List.of("SLOT-05"), selectSlotsInWeightOrder("new-run"));
    }

    private void insertRun(String runId, String status, String failedSlotId, Instant createdAt)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, status, failed_slot_id, created_at) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setString(3, failedSlotId);
            ps.setTimestamp(4, Timestamp.from(createdAt));
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, BigDecimal weight, String tieBreak, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, tie_break, selection_rank) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, weight);
            ps.setString(4, tieBreak);
            ps.setInt(5, rank);
            ps.executeUpdate();
        }
    }

    private List<String> selectSlotsInWeightOrder(String runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, selection_rank ASC")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                }
            }
        }
        return slots;
    }
}
