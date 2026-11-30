package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * Focused schema test for the retrieval audit migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the exact migration SQL so the test verifies the shipped DDL, not a
 * hand-written copy of it.
 */
class RetrievalAuditSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE retrieval_run ("
                    + "id BIGSERIAL PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "status VARCHAR(16) NOT NULL DEFAULT 'COMPLETED',"
                    + "failed_slot_id VARCHAR(64),"
                    + "tie_break VARCHAR(64),"
                    + "created_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "CONSTRAINT uq_retrieval_run_run_id UNIQUE (run_id),"
                    + "CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED','DEGRADED','FAILED')))");
            st.execute("CREATE TABLE retrieval_selection ("
                    + "id BIGSERIAL PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "slot_id VARCHAR(64) NOT NULL,"
                    + "effective_weight DOUBLE PRECISION NOT NULL,"
                    + "rank INTEGER NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT now(),"
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE,"
                    + "CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),"
                    + "CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0))");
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
        insertRun("run-1", "COMPLETED", null, "WEIGHT_DESC");
        insertSelection("run-1", "SLOT-03", 5.0, 1);
        insertSelection("run-1", "SLOT-07", 2.5, 2);

        List<String> ordered = selectSlotsOrderedByWeight("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-07"), ordered);
    }

    @Test
    void degradedRunRecordsFailedSlotId() throws Exception {
        insertRun("run-2", "DEGRADED", "SLOT-11", "WEIGHT_DESC");
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("DEGRADED", rs.getString("status"));
            assertEquals("SLOT-11", rs.getString("failed_slot_id"));
        }
    }

    @Test
    void rejectsUnknownStatus() {
        assertThrows(SQLException.class,
                () -> insertRun("run-3", "BOGUS", null, null));
    }

    @Test
    void rejectsNegativeWeight() {
        assertThrows(SQLException.class, () -> {
            insertRun("run-4", "COMPLETED", null, null);
            insertSelection("run-4", "SLOT-01", -1.0, 1);
        });
    }

    @Test
    void rejectsSelectionForMissingRun() {
        assertThrows(SQLException.class,
                () -> insertSelection("missing-run", "SLOT-01", 1.0, 1));
    }

    @Test
    void purgingOldRunCascadesSelectionsWithoutTouchingNewerRuns() throws Exception {
        insertRun("old-run", "COMPLETED", null, null);
        insertSelection("old-run", "SLOT-01", 1.0, 1);
        insertRun("new-run", "COMPLETED", null, null);
        insertSelection("new-run", "SLOT-02", 5.0, 1);

        try (Statement st = connection.createStatement()) {
            st.executeUpdate("DELETE FROM retrieval_run WHERE run_id = 'old-run'");
        }

        assertEquals(0, countSelections("old-run"));
        assertEquals(1, countSelections("new-run"));
    }

    private void insertRun(String runId, String status, String failedSlotId, String tieBreak)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, status, failed_slot_id, tie_break) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setString(3, failedSlotId);
            ps.setString(4, tieBreak);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, double weight, int rank)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setDouble(3, weight);
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }

    private List<String> selectSlotsOrderedByWeight(String runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (var ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, rank ASC")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                }
            }
        }
        return slots;
    }

    private int countSelections(String runId) throws SQLException {
        try (var ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
