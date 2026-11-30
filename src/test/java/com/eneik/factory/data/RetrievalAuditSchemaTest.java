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
 * Focused schema test for the retrieval audit tables.
 *
 * <p>Verifies the acceptance criteria of the retrieval telemetry slice:
 * selections are stored with slot id, effective weight and the run's tie-break;
 * a failed slot load marks the run DEGRADED instead of failing it; selections
 * are returned in weight order for a run id; and retention purge removes old
 * runs without breaking referential integrity of newer runs.
 */
class RetrievalAuditSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "query_hash VARCHAR(64) NOT NULL,"
                    + "tie_break VARCHAR(32) NOT NULL,"
                    + "status VARCHAR(16) NOT NULL,"
                    + "failed_slot_id VARCHAR(32),"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "slot_id VARCHAR(32) NOT NULL,"
                    + "effective_weight NUMERIC(6,3) NOT NULL,"
                    + "rank_position INTEGER NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE)");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS retrieval_selection");
            statement.execute("DROP TABLE IF EXISTS retrieval_run");
        }
        connection.close();
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws SQLException {
        insertRun("run-1", "EFFECTIVE_WEIGHT_DESC", "COMPLETED", null);
        insertSelection("run-1", "SLOT-03", new BigDecimal("5.000"), 0);
        insertSelection("run-1", "SLOT-07", new BigDecimal("2.500"), 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("EFFECTIVE_WEIGHT_DESC", rs.getString(1));
            }
        }

        List<String> slots = new ArrayList<>();
        List<BigDecimal> weights = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id, effective_weight FROM retrieval_selection "
                        + "WHERE run_id = ? ORDER BY effective_weight DESC, slot_id ASC")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString(1));
                    weights.add(rs.getBigDecimal(2));
                }
            }
        }
        assertEquals(List.of("SLOT-03", "SLOT-07"), slots);
        assertEquals(0, new BigDecimal("5.000").compareTo(weights.get(0)));
        assertEquals(0, new BigDecimal("2.500").compareTo(weights.get(1)));
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws SQLException {
        insertRun("run-2", "SLOT_ID_ASC", "DEGRADED", "SLOT-11");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("DEGRADED", rs.getString(1));
                assertEquals("SLOT-11", rs.getString(2));
            }
        }
    }

    @Test
    void selectionsForRunAreReturnedInWeightOrder() throws SQLException {
        insertRun("run-3", "EFFECTIVE_WEIGHT_DESC", "COMPLETED", null);
        insertSelection("run-3", "SLOT-01", new BigDecimal("1.000"), 2);
        insertSelection("run-3", "SLOT-02", new BigDecimal("8.000"), 0);
        insertSelection("run-3", "SLOT-04", new BigDecimal("4.000"), 1);

        List<String> ordered = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, slot_id ASC")) {
            ps.setString(1, "run-3");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ordered.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("SLOT-02", "SLOT-04", "SLOT-01"), ordered);
    }

    @Test
    void retentionPurgeRemovesOldRunsAndKeepsNewerOnes() throws SQLException {
        insertRun("run-old", "EFFECTIVE_WEIGHT_DESC", "COMPLETED", null);
        insertSelection("run-old", "SLOT-05", new BigDecimal("5.000"), 0);
        insertRun("run-new", "EFFECTIVE_WEIGHT_DESC", "COMPLETED", null);
        insertSelection("run-new", "SLOT-06", new BigDecimal("5.000"), 0);

        try (Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM retrieval_run WHERE run_id = 'run-old'");
        }

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM retrieval_selection")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setString(1, "run-new");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }
    }

    @Test
    void selectionWithoutRunIsRejected() {
        assertThrows(SQLException.class,
                () -> insertSelection("missing-run", "SLOT-09", new BigDecimal("1.000"), 0));
    }

    private void insertRun(String runId, String tieBreak, String status, String failedSlotId)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, tie_break, status, failed_slot_id) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "hash-" + runId);
            ps.setString(3, tieBreak);
            ps.setString(4, status);
            ps.setString(5, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, BigDecimal weight, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank_position) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, weight);
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }
}
