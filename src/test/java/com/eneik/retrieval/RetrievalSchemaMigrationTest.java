package com.eneik.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval decision schema.
 *
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL compatibility
 * mode and asserts the acceptance-criteria-relevant behaviour: weight-ordered reads by
 * run id, degraded-run marking, and retention purge that preserves newer runs.
 */
class RetrievalSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_schema;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223429786__create_retrieval_decision_tables.sql'");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void selectionsAreReturnedInWeightOrderForARun() throws SQLException {
        insertRun("run-1", "COMPLETED", null);
        insertSelection("run-1", "SLOT-03", 2.5, 1);
        insertSelection("run-1", "SLOT-11", 7.25, 0);
        insertSelection("run-1", "SLOT-00", 1.0, 2);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id, effective_weight FROM retrieval_selection "
                             + "WHERE run_id = 'run-1' "
                             + "ORDER BY effective_weight DESC, slot_id ASC")) {
            assertTrue(rs.next());
            assertEquals("SLOT-11", rs.getString("slot_id"));
            assertEquals(7.25, rs.getDouble("effective_weight"), 1e-9);
            assertTrue(rs.next());
            assertEquals("SLOT-03", rs.getString("slot_id"));
            assertEquals(2.5, rs.getDouble("effective_weight"), 1e-9);
            assertTrue(rs.next());
            assertEquals("SLOT-00", rs.getString("slot_id"));
            assertEquals(1.0, rs.getDouble("effective_weight"), 1e-9);
        }
    }

    @Test
    void degradedRunMustRecordFailedSlotId() throws SQLException {
        insertRun("run-2", "DEGRADED", "SLOT-07");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("DEGRADED", rs.getString("status"));
            assertEquals("SLOT-07", rs.getString("failed_slot_id"));
        }

        assertThrows(SQLException.class, () -> insertRun("run-3", "DEGRADED", null));
    }

    @Test
    void retentionPurgeRemovesOldRunsWithoutBreakingNewerOnes() throws SQLException {
        insertRun("run-old", "COMPLETED", null);
        insertSelection("run-old", "SLOT-01", 5.0, 0);
        insertRun("run-new", "COMPLETED", null);
        insertSelection("run-new", "SLOT-02", 5.0, 0);

        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "DELETE FROM retrieval_run WHERE run_id IN "
                            + "(SELECT run_id FROM retrieval_run WHERE run_id = 'run-old')");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-new'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-old'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }

    private void insertRun(String runId, String status, String failedSlotId) throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, tie_break, status, failed_slot_id) "
                        + "VALUES (?, ?, 'EFFECTIVE_WEIGHT_DESC', ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "0".repeat(64));
            ps.setString(3, status);
            ps.setString(4, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, double weight, int rank)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank_position) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setDouble(3, weight);
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }
}
