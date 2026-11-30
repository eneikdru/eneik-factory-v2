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
 * Focused schema verification for the retrieval decision audit tables.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the same DDL as the Flyway migration, so the constraints and the
 * weight-ordered read path are exercised without a live PostgreSQL instance.
 */
class RetrievalDecisionSchemaTest {

    private static final String DDL_RUN =
            "CREATE TABLE retrieval_run ("
            + " run_id VARCHAR(64) NOT NULL,"
            + " query_hash VARCHAR(64) NOT NULL,"
            + " started_at TIMESTAMP WITH TIME ZONE NOT NULL,"
            + " completed_at TIMESTAMP WITH TIME ZONE NULL,"
            + " status VARCHAR(16) NOT NULL,"
            + " degraded BOOLEAN NOT NULL DEFAULT FALSE,"
            + " failed_slot_id VARCHAR(32) NULL,"
            + " tie_break VARCHAR(32) NULL,"
            + " CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),"
            + " CONSTRAINT ck_retrieval_run_status"
            + "   CHECK (status IN ('RUNNING','COMPLETED','DEGRADED','FAILED')),"
            + " CONSTRAINT ck_retrieval_run_degraded_consistency"
            + "   CHECK ((degraded = FALSE AND failed_slot_id IS NULL)"
            + "       OR (degraded = TRUE AND failed_slot_id IS NOT NULL)),"
            + " CONSTRAINT ck_retrieval_run_completed_after_started"
            + "   CHECK (completed_at IS NULL OR completed_at >= started_at)"
            + ")";

    private static final String DDL_SELECTION =
            "CREATE TABLE retrieval_selection ("
            + " selection_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
            + " run_id VARCHAR(64) NOT NULL,"
            + " slot_id VARCHAR(32) NOT NULL,"
            + " rank_position INTEGER NOT NULL,"
            + " effective_weight NUMERIC(10,4) NOT NULL,"
            + " tier VARCHAR(8) NOT NULL,"
            + " created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + " CONSTRAINT fk_retrieval_selection_run"
            + "   FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE,"
            + " CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),"
            + " CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0),"
            + " CONSTRAINT ck_retrieval_selection_weight_non_negative CHECK (effective_weight >= 0),"
            + " CONSTRAINT ck_retrieval_selection_tier CHECK (tier IN ('T1','T2','T3'))"
            + ")";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_schema;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement st = connection.createStatement()) {
            st.execute("DROP TABLE IF EXISTS retrieval_selection");
            st.execute("DROP TABLE IF EXISTS retrieval_run");
            st.execute(DDL_RUN);
            st.execute(DDL_SELECTION);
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
        insertRun("run-1", "COMPLETED", false, null, "WEIGHT_DESC_THEN_SLOT_ASC");
        insertSelection("run-1", "SLOT-03", 1, new BigDecimal("5.0000"), "T3");
        insertSelection("run-1", "SLOT-07", 2, new BigDecimal("2.5000"), "T2");

        List<String> ordered = selectionsInWeightOrder("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-07"), ordered);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("WEIGHT_DESC_THEN_SLOT_ASC", rs.getString(1));
            }
        }
    }

    @Test
    void degradedRunRequiresFailedSlotId() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertRun("run-bad", "DEGRADED", true, null, "WEIGHT_DESC"));

        insertRun("run-degraded", "DEGRADED", true, "SLOT-11", "WEIGHT_DESC");
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-degraded");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertTrue(rs.getBoolean(1));
                assertEquals("SLOT-11", rs.getString(2));
            }
        }
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws SQLException {
        insertRun("run-old", "COMPLETED", false, null, "WEIGHT_DESC");
        insertSelection("run-old", "SLOT-01", 1, new BigDecimal("1.0000"), "T1");
        insertRun("run-new", "COMPLETED", false, null, "WEIGHT_DESC");
        insertSelection("run-new", "SLOT-02", 1, new BigDecimal("5.0000"), "T3");

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-old");
            assertEquals(1, ps.executeUpdate());
        }

        assertEquals(List.of("SLOT-02"), selectionsInWeightOrder("run-new"));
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
    void rejectsUnknownTierAndNegativeWeight() throws SQLException {
        insertRun("run-2", "COMPLETED", false, null, "WEIGHT_DESC");
        assertThrows(SQLException.class,
                () -> insertSelection("run-2", "SLOT-04", 1, new BigDecimal("1.0000"), "T9"));
        assertThrows(SQLException.class,
                () -> insertSelection("run-2", "SLOT-05", 1, new BigDecimal("-1.0000"), "T1"));
    }

    @Test
    void rejectsSelectionForMissingRun() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertSelection("run-absent", "SLOT-06", 1, new BigDecimal("1.0000"), "T1"));
        assertFalse(runExists("run-absent"));
    }

    private void insertRun(String runId, String status, boolean degraded,
                           String failedSlotId, String tieBreak) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, started_at, status, degraded,"
                        + " failed_slot_id, tie_break) VALUES (?, ?, CURRENT_TIMESTAMP, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "hash-" + runId);
            ps.setString(3, status);
            ps.setBoolean(4, degraded);
            ps.setString(5, failedSlotId);
            ps.setString(6, tieBreak);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, int rank,
                                 BigDecimal weight, String tier) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, rank_position,"
                        + " effective_weight, tier) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setInt(3, rank);
            ps.setBigDecimal(4, weight);
            ps.setString(5, tier);
            ps.executeUpdate();
        }
    }

    private List<String> selectionsInWeightOrder(String runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ?"
                        + " ORDER BY effective_weight DESC, rank_position ASC")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString(1));
                }
            }
        }
        return slots;
    }

    private boolean runExists(String runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1) > 0;
            }
        }
    }
}
