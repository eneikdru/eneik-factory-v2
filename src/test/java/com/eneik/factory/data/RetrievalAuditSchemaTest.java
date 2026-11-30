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
 * (V20261129223429786__create_retrieval_audit_schema.sql).
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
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
                "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        applyMigration(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private static void applyMigration(Connection connection) throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String ddl = raw.trim();
                if (!ddl.isEmpty()) {
                    statement.execute(ddl);
                }
            }
        }
    }

    private void insertRun(String runId, String status, boolean degraded, String failedSlotId,
                           String tieBreak) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, status, degraded, failed_slot_id, tie_break) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setBoolean(3, degraded);
            ps.setString(4, failedSlotId);
            ps.setString(5, tieBreak);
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
        insertRun("run-1", "COMPLETED", false, null, "LOWEST_SLOT_ID");
        insertSelection("run-1", "SLOT-03", "5.0000", 1);
        insertSelection("run-1", "SLOT-07", "2.5000", 2);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT tie_break FROM retrieval_run WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("LOWEST_SLOT_ID", rs.getString(1));
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void degradedRunRecordsFailedSlotId() throws Exception {
        insertRun("run-2", "DEGRADED", true, "SLOT-11", "LOWEST_SLOT_ID");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT status, degraded, failed_slot_id FROM retrieval_run "
                             + "WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("DEGRADED", rs.getString(1));
            assertTrue(rs.getBoolean(2));
            assertEquals("SLOT-11", rs.getString(3));
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(SQLException.class,
                () -> insertRun("run-3", "DEGRADED", true, null, "LOWEST_SLOT_ID"));
    }

    @Test
    void degradedRunCannotAlsoBeFailed() {
        assertThrows(SQLException.class,
                () -> insertRun("run-4", "FAILED", true, "SLOT-02", "LOWEST_SLOT_ID"));
    }

    @Test
    void selectionsForRunAreReturnedInWeightOrder() throws Exception {
        insertRun("run-5", "COMPLETED", false, null, "LOWEST_SLOT_ID");
        insertSelection("run-5", "SLOT-01", "1.0000", 3);
        insertSelection("run-5", "SLOT-09", "8.0000", 1);
        insertSelection("run-5", "SLOT-04", "2.5000", 2);

        List<String> ordered = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, slot_id")) {
            ps.setString(1, "run-5");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ordered.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("SLOT-09", "SLOT-04", "SLOT-01"), ordered);
    }

    @Test
    void duplicateSlotInSameRunIsRejected() throws Exception {
        insertRun("run-6", "COMPLETED", false, null, "LOWEST_SLOT_ID");
        insertSelection("run-6", "SLOT-05", "5.0000", 1);
        assertThrows(SQLException.class, () -> insertSelection("run-6", "SLOT-05", "5.0000", 2));
    }

    @Test
    void selectionWithoutRunIsRejected() {
        assertThrows(SQLException.class, () -> insertSelection("missing-run", "SLOT-01", "1.0000", 1));
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws Exception {
        insertRun("old-run", "COMPLETED", false, null, "LOWEST_SLOT_ID");
        insertSelection("old-run", "SLOT-01", "1.0000", 1);
        insertRun("new-run", "COMPLETED", false, null, "LOWEST_SLOT_ID");
        insertSelection("new-run", "SLOT-02", "5.0000", 1);

        // Retention: delete child rows first, then the header, in one transaction.
        connection.setAutoCommit(false);
        try (PreparedStatement deleteSelections = connection.prepareStatement(
                "DELETE FROM retrieval_selection WHERE run_id IN "
                        + "(SELECT run_id FROM retrieval_run WHERE run_id = ?)")) {
            deleteSelections.setString(1, "old-run");
            deleteSelections.executeUpdate();
        }
        try (PreparedStatement deleteRun = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            deleteRun.setString(1, "old-run");
            deleteRun.executeUpdate();
        }
        connection.commit();
        connection.setAutoCommit(true);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'new-run'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_run WHERE run_id = 'new-run'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }
}
