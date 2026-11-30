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
 * Focused schema verification for the retrieval decision audit tables.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so
 * the migration file itself is exercised, not a hand-written copy of it.
 */
class RetrievalDecisionSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_decision_audit.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(MIGRATION)), java.nio.charset.StandardCharsets.UTF_8);
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";\\s*\\n")) {
                String trimmed = statement.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                st.execute(trimmed);
            }
        }
    }

    private void insertRun(String runId, String status, String failedSlotId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, tie_break, status, failed_slot_id) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "a".repeat(64));
            ps.setString(3, "EFFECTIVE_WEIGHT_DESC");
            ps.setString(4, status);
            ps.setString(5, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String weight, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank) "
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
        insertRun("run-1", "COMPLETED", null);
        insertSelection("run-1", "SLOT-03", "5.0000", 1);
        insertSelection("run-1", "SLOT-07", "2.5000", 2);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id, effective_weight FROM retrieval_selection "
                        + "WHERE run_id = ? ORDER BY effective_weight DESC, slot_id ASC")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                List<String> slots = new ArrayList<>();
                List<BigDecimal> weights = new ArrayList<>();
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                    weights.add(rs.getBigDecimal("effective_weight"));
                }
                assertEquals(List.of("SLOT-03", "SLOT-07"), slots);
                assertEquals(0, new BigDecimal("5.0000").compareTo(weights.get(0)));
                assertEquals(0, new BigDecimal("2.5000").compareTo(weights.get(1)));
            }
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-1");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("EFFECTIVE_WEIGHT_DESC", rs.getString("tie_break"));
            }
        }
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        insertRun("run-2", "DEGRADED", "SLOT-11");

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
    void selectionRequiresExistingRun() {
        assertThrows(SQLException.class,
                () -> insertSelection("missing-run", "SLOT-01", "1.0000", 1));
    }

    @Test
    void duplicateSelectionForSameRunIsRejected() throws Exception {
        insertRun("run-4", "COMPLETED", null);
        insertSelection("run-4", "SLOT-01", "1.0000", 1);
        assertThrows(SQLException.class,
                () -> insertSelection("run-4", "SLOT-01", "1.0000", 2));
    }

    @Test
    void weightOutsideCeilingIsRejected() throws Exception {
        insertRun("run-5", "COMPLETED", null);
        assertThrows(SQLException.class,
                () -> insertSelection("run-5", "SLOT-01", "9.0000", 1));
    }
}
