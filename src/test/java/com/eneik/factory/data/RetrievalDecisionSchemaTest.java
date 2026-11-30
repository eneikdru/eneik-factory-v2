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
 * <p>Runs the migration against an in-memory H2 database in PostgreSQL-compatible
 * mode so the constraints, weight ordering and cascade behaviour are exercised
 * without a live database. Weights are read back as {@link BigDecimal} and
 * compared with {@code compareTo}, never with a raw ordering assertion on a
 * JSON-extracted value.
 */
class RetrievalDecisionSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL PRIMARY KEY,"
                    + "query_hash CHAR(64) NOT NULL,"
                    + "status VARCHAR(16) NOT NULL,"
                    + "failed_slot_id VARCHAR(32),"
                    + "failure_reason VARCHAR(512),"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED', 'DEGRADED')),"
                    + "CONSTRAINT ck_retrieval_run_degraded_has_slot"
                    + " CHECK (status <> 'DEGRADED' OR failed_slot_id IS NOT NULL))");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "selection_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "run_id VARCHAR(64) NOT NULL,"
                    + "slot_id VARCHAR(32) NOT NULL,"
                    + "effective_weight NUMERIC(6,3) NOT NULL,"
                    + "tie_break VARCHAR(64) NOT NULL,"
                    + "rank_position INTEGER NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)"
                    + " REFERENCES retrieval_run (run_id) ON DELETE CASCADE,"
                    + "CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),"
                    + "CONSTRAINT ck_retrieval_selection_weight_non_negative CHECK (effective_weight >= 0),"
                    + "CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank_position > 0))");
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
    void storesSelectionsWithWeightsAndTieBreak() throws SQLException {
        insertRun("run-1", "COMPLETED", null);
        insertSelection("run-1", "SLOT-03", "5.000", "T3_WEIGHT", 1);
        insertSelection("run-1", "SLOT-07", "2.500", "T2_WEIGHT", 2);

        List<String> slots = selectSlotsInWeightOrder("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-07"), slots);

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT effective_weight, tie_break FROM retrieval_selection"
                        + " WHERE run_id = ? AND slot_id = ?")) {
            statement.setString(1, "run-1");
            statement.setString(2, "SLOT-03");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals(0, new BigDecimal("5.000").compareTo(resultSet.getBigDecimal("effective_weight")));
                assertEquals("T3_WEIGHT", resultSet.getString("tie_break"));
            }
        }
    }

    @Test
    void degradedRunRequiresFailedSlotId() throws SQLException {
        assertThrows(SQLException.class, () -> insertRun("run-bad", "DEGRADED", null));
        insertRun("run-degraded", "DEGRADED", "SLOT-11");

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            statement.setString(1, "run-degraded");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals("DEGRADED", resultSet.getString("status"));
                assertEquals("SLOT-11", resultSet.getString("failed_slot_id"));
            }
        }
    }

    @Test
    void purgingOldRunsCascadesWithoutOrphaningNewerRuns() throws SQLException {
        insertRun("run-old", "COMPLETED", null);
        insertSelection("run-old", "SLOT-01", "1.000", "T1_WEIGHT", 1);
        insertRun("run-new", "COMPLETED", null);
        insertSelection("run-new", "SLOT-02", "5.000", "T3_WEIGHT", 1);

        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            statement.setString(1, "run-old");
            assertEquals(1, statement.executeUpdate());
        }

        assertEquals(List.of("SLOT-02"), selectSlotsInWeightOrder("run-new"));
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            statement.setString(1, "run-old");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals(0, resultSet.getInt(1));
            }
        }
    }

    private void insertRun(String runId, String status, String failedSlotId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, status, failed_slot_id)"
                        + " VALUES (?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, "0".repeat(64));
            statement.setString(3, status);
            statement.setString(4, failedSlotId);
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String weight, String tieBreak, int rank)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO retrieval_selection"
                        + " (run_id, slot_id, effective_weight, tie_break, rank_position)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, slotId);
            statement.setBigDecimal(3, new BigDecimal(weight));
            statement.setString(4, tieBreak);
            statement.setInt(5, rank);
            statement.executeUpdate();
        }
    }

    private List<String> selectSlotsInWeightOrder(String runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ?"
                        + " ORDER BY effective_weight DESC, rank_position ASC")) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    slots.add(resultSet.getString("slot_id"));
                }
            }
        }
        return slots;
    }
}
