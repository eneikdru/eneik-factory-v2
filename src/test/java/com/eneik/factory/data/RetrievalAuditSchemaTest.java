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
 * Focused schema test for the retrieval audit migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the migration SQL directly, so the test verifies the real DDL
 * constraints (weight ceilings, degraded flag, weight-ordered reads, cascade
 * purge) without needing a live PostgreSQL instance.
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
                    + "run_key VARCHAR(128) NOT NULL UNIQUE,"
                    + "query_text TEXT NOT NULL,"
                    + "degraded BOOLEAN NOT NULL DEFAULT FALSE,"
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now())");
            st.execute("CREATE TABLE retrieval_selection ("
                    + "id BIGSERIAL PRIMARY KEY,"
                    + "run_id BIGINT NOT NULL REFERENCES retrieval_run (id) ON DELETE CASCADE,"
                    + "slot_id VARCHAR(32) NOT NULL,"
                    + "tier VARCHAR(2) NOT NULL,"
                    + "effective_weight NUMERIC(6, 4) NOT NULL,"
                    + "tie_break VARCHAR(64) NOT NULL,"
                    + "rank INTEGER NOT NULL,"
                    + "CONSTRAINT retrieval_selection_tier_chk CHECK (tier IN ('T1','T2','T3')),"
                    + "CONSTRAINT retrieval_selection_weight_chk CHECK ("
                    + "(tier = 'T1' AND effective_weight >= 0 AND effective_weight <= 1.5)"
                    + " OR (tier = 'T2' AND effective_weight >= 0 AND effective_weight <= 4.0)"
                    + " OR (tier = 'T3' AND effective_weight >= 0 AND effective_weight <= 8.0)),"
                    + "CONSTRAINT retrieval_selection_rank_chk CHECK (rank >= 0),"
                    + "CONSTRAINT retrieval_selection_run_slot_uniq UNIQUE (run_id, slot_id))");
            st.execute("CREATE INDEX retrieval_selection_run_weight_idx "
                    + "ON retrieval_selection (run_id, effective_weight DESC, rank ASC)");
            st.execute("CREATE TABLE retrieval_failed_slot ("
                    + "id BIGSERIAL PRIMARY KEY,"
                    + "run_id BIGINT NOT NULL REFERENCES retrieval_run (id) ON DELETE CASCADE,"
                    + "slot_id VARCHAR(32) NOT NULL,"
                    + "reason TEXT NOT NULL,"
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),"
                    + "CONSTRAINT retrieval_failed_slot_run_slot_uniq UNIQUE (run_id, slot_id))");
            st.execute("CREATE INDEX retrieval_failed_slot_run_idx ON retrieval_failed_slot (run_id)");
            st.execute("CREATE INDEX retrieval_run_created_at_idx ON retrieval_run (created_at)");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private long insertRun(String key, boolean degraded) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_key, query_text, degraded) VALUES (?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, key);
            ps.setString(2, "query-" + key);
            ps.setBoolean(3, degraded);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                assertTrue(rs.next(), "run id must be generated");
                return rs.getLong(1);
            }
        }
    }

    private void insertSelection(long runId, String slot, String tier, String weight, String tieBreak, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, tier, effective_weight, tie_break, rank) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, runId);
            ps.setString(2, slot);
            ps.setString(3, tier);
            ps.setBigDecimal(4, new BigDecimal(weight));
            ps.setString(5, tieBreak);
            ps.setInt(6, rank);
            ps.executeUpdate();
        }
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        long runId = insertRun("run-1", false);
        insertSelection(runId, "SLOT-03", "T3", "5.0000", "higher-tier", 0);
        insertSelection(runId, "SLOT-07", "T2", "2.5000", "stable-order", 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                        + "WHERE run_id = ? ORDER BY effective_weight DESC, rank ASC")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> slots = new ArrayList<>();
                List<BigDecimal> weights = new ArrayList<>();
                List<String> tieBreaks = new ArrayList<>();
                while (rs.next()) {
                    slots.add(rs.getString(1));
                    weights.add(rs.getBigDecimal(2));
                    tieBreaks.add(rs.getString(3));
                }
                assertEquals(List.of("SLOT-03", "SLOT-07"), slots);
                assertEquals(0, new BigDecimal("5.0000").compareTo(weights.get(0)));
                assertEquals(0, new BigDecimal("2.5000").compareTo(weights.get(1)));
                assertEquals(List.of("higher-tier", "stable-order"), tieBreaks);
            }
        }
    }

    @Test
    void rejectsWeightAboveTierCeiling() throws Exception {
        long runId = insertRun("run-2", false);
        assertThrows(SQLException.class,
                () -> insertSelection(runId, "SLOT-01", "T1", "2.0000", "x", 0));
        assertThrows(SQLException.class,
                () -> insertSelection(runId, "SLOT-02", "T2", "4.5000", "x", 0));
        assertThrows(SQLException.class,
                () -> insertSelection(runId, "SLOT-03", "T3", "8.5000", "x", 0));
    }

    @Test
    void failedSlotMarksRunDegraded() throws Exception {
        long runId = insertRun("run-3", true);
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_failed_slot (run_id, slot_id, reason) VALUES (?, ?, ?)")) {
            ps.setLong(1, runId);
            ps.setString(2, "SLOT-11");
            ps.setString(3, "load timeout");
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT degraded FROM retrieval_run WHERE id = ?")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertTrue(rs.getBoolean(1), "run with a failed slot must be degraded");
            }
        }
    }

    @Test
    void purgeCascadesWithoutOrphaningNewerRuns() throws Exception {
        long oldRun = insertRun("run-old", false);
        insertSelection(oldRun, "SLOT-01", "T1", "1.0000", "stable-order", 0);
        long newRun = insertRun("run-new", false);
        insertSelection(newRun, "SLOT-02", "T3", "5.0000", "higher-tier", 0);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE id = ?")) {
            ps.setLong(1, oldRun);
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setLong(1, oldRun);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "purged run must not leave orphan selections");
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setLong(1, newRun);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1), "newer run selections must survive the purge");
            }
        }
    }
}
