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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the retrieval audit tables.
 *
 * <p>Uses an in-memory H2 database in MySQL compatibility mode so the migration
 * file is exercised as written. All ids and timestamps are fixed literals: no
 * clock or random source feeds any asserted value.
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
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private void insertRun(String runId, String status, String tieBreak, String failedSlotId)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, created_at, status, tie_break, failed_slot_id) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setTimestamp(2, Timestamp.valueOf("2026-11-29 22:34:29"));
            ps.setString(3, status);
            ps.setString(4, tieBreak);
            ps.setString(5, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String weight, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank_position) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, new BigDecimal(weight));
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        insertRun("run-1", "COMPLETED", "LOWEST_SLOT_ID", null);
        insertSelection("run-1", "SLOT-03", "5.0000", 1);
        insertSelection("run-1", "SLOT-07", "2.5000", 2);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("LOWEST_SLOT_ID", rs.getString("tie_break"));
            }
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT effective_weight FROM retrieval_selection "
                        + "WHERE run_id = ? AND slot_id = ?")) {
            ps.setString(1, "run-1");
            ps.setString(2, "SLOT-03");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                BigDecimal stored = rs.getBigDecimal("effective_weight");
                assertEquals(0, new BigDecimal("5.0000").compareTo(stored));
            }
        }
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        insertRun("run-2", "DEGRADED", "LOWEST_SLOT_ID", "SLOT-11");
        insertSelection("run-2", "SLOT-01", "1.0000", 1);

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
                () -> insertRun("run-3", "DEGRADED", "LOWEST_SLOT_ID", null));
    }

    @Test
    void selectionsForRunAreReturnedInWeightOrder() throws Exception {
        insertRun("run-4", "COMPLETED", "LOWEST_SLOT_ID", null);
        insertSelection("run-4", "SLOT-02", "2.5000", 2);
        insertSelection("run-4", "SLOT-05", "8.0000", 1);
        insertSelection("run-4", "SLOT-09", "1.0000", 3);

        List<String> ordered = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, rank_position ASC")) {
            ps.setString(1, "run-4");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ordered.add(rs.getString("slot_id"));
                }
            }
        }
        assertEquals(List.of("SLOT-05", "SLOT-02", "SLOT-09"), ordered);
    }

    @Test
    void retentionPurgeRemovesOldRunsWithoutBreakingNewerRuns() throws Exception {
        insertRun("run-old", "COMPLETED", "LOWEST_SLOT_ID", null);
        insertSelection("run-old", "SLOT-01", "1.0000", 1);
        insertRun("run-new", "COMPLETED", "LOWEST_SLOT_ID", null);
        insertSelection("run-new", "SLOT-04", "5.0000", 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-old");
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setString(1, "run-old");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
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
}
