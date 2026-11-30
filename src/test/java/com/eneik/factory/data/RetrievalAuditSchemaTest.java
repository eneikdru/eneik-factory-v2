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
 * Focused schema test for the retrieval audit migration
 * V20261129223429786__create_retrieval_audit_schema.sql.
 *
 * <p>Runs against an in-memory H2 database in MySQL compatibility mode and
 * applies the migration file verbatim, so the assertions exercise the real DDL
 * rather than a hand-written copy of it.
 */
class RetrievalAuditSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_audit_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(MIGRATION)), java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String statementText : sql.split(";")) {
                String trimmed = statementText.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private void insertRun(String runId, String status, String failedSlotId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, status, failed_slot_id) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "hash-" + runId);
            ps.setString(3, status);
            ps.setString(4, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String weight, int rank, String tieBreak)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank_position, tie_break)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, new BigDecimal(weight));
            ps.setInt(4, rank);
            ps.setString(5, tieBreak);
            ps.executeUpdate();
        }
    }

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() throws Exception {
        insertRun("run-1", "COMPLETED", null);
        insertSelection("run-1", "SLOT-03", "5.000", 1, "HIGHER_TIER");
        insertSelection("run-1", "SLOT-07", "2.500", 2, "RECENCY");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection"
                        + " WHERE run_id = ? ORDER BY effective_weight DESC, rank_position ASC")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                List<String> slots = new ArrayList<>();
                List<BigDecimal> weights = new ArrayList<>();
                List<String> tieBreaks = new ArrayList<>();
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                    weights.add(rs.getBigDecimal("effective_weight"));
                    tieBreaks.add(rs.getString("tie_break"));
                }
                assertEquals(List.of("SLOT-03", "SLOT-07"), slots);
                assertEquals(0, new BigDecimal("5.000").compareTo(weights.get(0)));
                assertEquals(0, new BigDecimal("2.500").compareTo(weights.get(1)));
                assertEquals(List.of("HIGHER_TIER", "RECENCY"), tieBreaks);
            }
        }
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        insertRun("run-2", "DEGRADED", "SLOT-11");
        insertSelection("run-2", "SLOT-01", "1.000", 1, "BASE_FLOOR");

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
    void degradedStatusRequiresFailedSlot() {
        assertThrows(SQLException.class, () -> insertRun("run-3", "DEGRADED", null));
    }

    @Test
    void duplicateSelectionForSameRunAndSlotIsRejected() throws Exception {
        insertRun("run-4", "COMPLETED", null);
        insertSelection("run-4", "SLOT-05", "5.000", 1, "HIGHER_TIER");
        assertThrows(SQLException.class,
                () -> insertSelection("run-4", "SLOT-05", "5.000", 2, "RECENCY"));
    }

    @Test
    void retentionPurgeRemovesSelectionsWithoutBreakingNewerRuns() throws Exception {
        insertRun("old-run", "COMPLETED", null);
        insertSelection("old-run", "SLOT-02", "2.500", 1, "RECENCY");
        insertRun("new-run", "COMPLETED", null);
        insertSelection("new-run", "SLOT-04", "5.000", 1, "HIGHER_TIER");

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "old-run");
            assertEquals(1, ps.executeUpdate());
        }

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'old-run'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'new-run'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }
}
