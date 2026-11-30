package com.eneik.factory.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused verification of the retrieval audit schema (BARCAN-TAG-08).
 * Each test maps to one acceptance criterion of the retrieval telemetry slice.
 */
class RetrievalAuditSchemaMigrationTest {

    private static final String URL =
            "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

    @BeforeEach
    void migrate() {
        Flyway.configure()
                .dataSource(URL, "sa", "")
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load()
                .clean();
        Flyway.configure()
                .dataSource(URL, "sa", "")
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(URL, "sa", "");
    }

    private void insertRun(Connection c, String runId, String status, String reason) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_fingerprint, status, degraded_reason) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "fp-" + runId);
            ps.setString(3, status);
            ps.setString(4, reason);
            ps.executeUpdate();
        }
    }

    private void insertSelection(Connection c, String runId, String slotId,
                                 String weight, String tieBreak, int rank) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO retrieval_selection "
                        + "(run_id, slot_id, effective_weight, tie_break, selection_rank) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, new BigDecimal(weight));
            ps.setString(4, tieBreak);
            ps.setInt(5, rank);
            ps.executeUpdate();
        }
    }

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() throws Exception {
        try (Connection c = connect()) {
            insertRun(c, "run-1", "COMPLETED", null);
            insertSelection(c, "run-1", "SLOT-03", "5.000", "TIER_THEN_WEIGHT", 0);
            insertSelection(c, "run-1", "SLOT-07", "2.500", "TIER_THEN_WEIGHT", 1);

            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery(
                         "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                                 + "WHERE run_id = 'run-1' ORDER BY effective_weight DESC")) {
                assertTrue(rs.next());
                assertEquals("SLOT-03", rs.getString(1));
                assertEquals(0, new BigDecimal("5.000").compareTo(rs.getBigDecimal(2)));
                assertEquals("TIER_THEN_WEIGHT", rs.getString(3));
                assertTrue(rs.next());
                assertEquals("SLOT-07", rs.getString(1));
                assertEquals(0, new BigDecimal("2.500").compareTo(rs.getBigDecimal(2)));
            }
        }
    }

    @Test
    void failedSlotLoadMarksRunDegradedAndKeepsFailedSlotId() throws Exception {
        try (Connection c = connect()) {
            insertRun(c, "run-2", "DEGRADED", "slot load failed");
            insertSelection(c, "run-2", "SLOT-01", "1.000", "TIER_THEN_WEIGHT", 0);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO retrieval_failed_slot (run_id, slot_id, failure_kind) VALUES (?, ?, ?)")) {
                ps.setString(1, "run-2");
                ps.setString(2, "SLOT-09");
                ps.setString(3, "LOAD_ERROR");
                ps.executeUpdate();
            }

            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery(
                         "SELECT status FROM retrieval_run WHERE run_id = 'run-2'")) {
                assertTrue(rs.next());
                assertEquals("DEGRADED", rs.getString(1));
            }
            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery(
                         "SELECT slot_id FROM retrieval_failed_slot WHERE run_id = 'run-2'")) {
                assertTrue(rs.next());
                assertEquals("SLOT-09", rs.getString(1));
            }
        }
    }

    @Test
    void degradedRunRequiresReason() throws Exception {
        try (Connection c = connect()) {
            assertThrows(SQLException.class, () -> insertRun(c, "run-3", "DEGRADED", null));
        }
    }

    @Test
    void selectionsForRunAreReturnedInWeightOrder() throws Exception {
        try (Connection c = connect()) {
            insertRun(c, "run-4", "COMPLETED", null);
            insertSelection(c, "run-4", "SLOT-02", "1.000", "TIER_THEN_WEIGHT", 2);
            insertSelection(c, "run-4", "SLOT-05", "8.000", "TIER_THEN_WEIGHT", 0);
            insertSelection(c, "run-4", "SLOT-11", "4.000", "TIER_THEN_WEIGHT", 1);

            List<String> ordered = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                            + "ORDER BY effective_weight DESC, selection_rank ASC")) {
                ps.setString(1, "run-4");
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ordered.add(rs.getString(1));
                    }
                }
            }
            assertEquals(List.of("SLOT-05", "SLOT-11", "SLOT-02"), ordered);
        }
    }

    @Test
    void retentionPurgeKeepsNewerRunsReferentiallyIntact() throws Exception {
        try (Connection c = connect()) {
            insertRun(c, "run-old", "COMPLETED", null);
            insertSelection(c, "run-old", "SLOT-01", "1.000", "TIER_THEN_WEIGHT", 0);
            insertRun(c, "run-new", "COMPLETED", null);
            insertSelection(c, "run-new", "SLOT-02", "5.000", "TIER_THEN_WEIGHT", 0);

            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM retrieval_run WHERE run_id = ?")) {
                ps.setString(1, "run-old");
                assertEquals(1, ps.executeUpdate());
            }

            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery(
                         "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-old'")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery(
                         "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-new'")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }
    }
}
