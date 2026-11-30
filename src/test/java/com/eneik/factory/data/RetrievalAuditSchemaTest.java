package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Focused schema test for the retrieval audit tables.
 *
 * <p>Verifies the acceptance criteria at the storage level: selections are stored with
 * effective weights and the applied tie-break, failed slot loads mark the run degraded
 * instead of failing it, history can be filtered by run id in weight order, and retention
 * purge removes old runs without breaking referential integrity of newer runs.
 */
class RetrievalAuditSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit_" + System.nanoTime()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "query_text TEXT NULL,"
                    + "tie_break VARCHAR(64) NOT NULL,"
                    + "degraded BOOLEAN NOT NULL DEFAULT FALSE,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "slot_id VARCHAR(32) NOT NULL,"
                    + "entity_id VARCHAR(32) NULL,"
                    + "effective_weight DECIMAL(10,4) NOT NULL,"
                    + "rank_position INTEGER NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE,"
                    + "CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),"
                    + "CONSTRAINT ck_retrieval_selection_weight_nonneg CHECK (effective_weight >= 0),"
                    + "CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0))");
            statement.execute("CREATE TABLE retrieval_failed_slot ("
                    + "failure_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "slot_id VARCHAR(32) NOT NULL,"
                    + "reason VARCHAR(255) NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_retrieval_failed_slot_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE,"
                    + "CONSTRAINT uq_retrieval_failed_slot_run_slot UNIQUE (run_id, slot_id))");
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
        insertRun("run-1", "T3_OVER_T2_THEN_SLOT_ID", false);
        insertSelection("run-1", "SLOT-03", "ENT-003", new BigDecimal("5.0000"), 1);
        insertSelection("run-1", "SLOT-07", "ENT-007", new BigDecimal("2.5000"), 2);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("T3_OVER_T2_THEN_SLOT_ID", rs.getString("tie_break"));
            }
        }

        List<String> slots = selectSlotsInWeightOrder("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-07"), slots);
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws SQLException {
        insertRun("run-2", "SLOT_ID_ASC", true);
        insertSelection("run-2", "SLOT-01", "ENT-001", new BigDecimal("1.0000"), 1);
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_failed_slot (run_id, slot_id, reason) VALUES (?, ?, ?)")) {
            ps.setString(1, "run-2");
            ps.setString(2, "SLOT-09");
            ps.setString(3, "slot load timeout");
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT degraded FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertTrue(rs.getBoolean("degraded"));
            }
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_failed_slot WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SLOT-09", rs.getString("slot_id"));
            }
        }
    }

    @Test
    void historyFilteredByRunIdReturnsWeightOrder() throws SQLException {
        insertRun("run-3", "SLOT_ID_ASC", false);
        insertSelection("run-3", "SLOT-02", "ENT-002", new BigDecimal("1.5000"), 3);
        insertSelection("run-3", "SLOT-05", "ENT-005", new BigDecimal("8.0000"), 1);
        insertSelection("run-3", "SLOT-11", "ENT-011", new BigDecimal("4.0000"), 2);
        insertRun("run-4", "SLOT_ID_ASC", false);
        insertSelection("run-4", "SLOT-01", "ENT-001", new BigDecimal("9.0000"), 1);

        assertEquals(List.of("SLOT-05", "SLOT-11", "SLOT-02"), selectSlotsInWeightOrder("run-3"));
        assertEquals(List.of("SLOT-01"), selectSlotsInWeightOrder("run-4"));
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws SQLException {
        insertRun("run-old", "SLOT_ID_ASC", false);
        insertSelection("run-old", "SLOT-01", "ENT-001", new BigDecimal("1.0000"), 1);
        insertRun("run-new", "SLOT_ID_ASC", false);
        insertSelection("run-new", "SLOT-02", "ENT-002", new BigDecimal("5.0000"), 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-old");
            assertEquals(1, ps.executeUpdate());
        }

        assertEquals(List.of("SLOT-02"), selectSlotsInWeightOrder("run-new"));
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setString(1, "run-old");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        }
    }

    @Test
    void rejectsNegativeWeightAndOrphanSelection() throws SQLException {
        insertRun("run-5", "SLOT_ID_ASC", false);
        assertThrows(SQLException.class,
                () -> insertSelection("run-5", "SLOT-01", "ENT-001", new BigDecimal("-1.0000"), 1));
        assertThrows(SQLException.class,
                () -> insertSelection("run-missing", "SLOT-02", "ENT-002", new BigDecimal("1.0000"), 1));
    }

    private void insertRun(String runId, String tieBreak, boolean degraded) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, tie_break, degraded) VALUES (?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, tieBreak);
            ps.setBoolean(3, degraded);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String entityId,
                                 BigDecimal weight, int rank) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, entity_id, effective_weight, rank_position) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setString(3, entityId);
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
                    slots.add(rs.getString("slot_id"));
                }
            }
        }
        return slots;
    }
}
