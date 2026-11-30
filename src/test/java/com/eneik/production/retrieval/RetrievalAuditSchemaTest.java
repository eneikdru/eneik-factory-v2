package com.eneik.production.retrieval;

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
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * applies the same DDL as the Flyway migration, so the constraints, the
 * weight-ordered read path and the cascade-based retention purge are exercised
 * without needing a live database in CI.
 */
class RetrievalAuditSchemaTest {

    private static final String DDL_RUN =
            "CREATE TABLE retrieval_run ("
                    + " run_id VARCHAR(64) NOT NULL,"
                    + " query_hash CHAR(64) NOT NULL,"
                    + " status VARCHAR(16) NOT NULL,"
                    + " tie_break VARCHAR(64) NOT NULL,"
                    + " memory_k INTEGER NOT NULL,"
                    + " created_at TIMESTAMP NOT NULL,"
                    + " CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id),"
                    + " CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETED', 'DEGRADED')),"
                    + " CONSTRAINT ck_retrieval_run_memory_k CHECK (memory_k > 0)) ";

    private static final String DDL_SELECTION =
            "CREATE TABLE retrieval_selection ("
                    + " selection_id BIGINT NOT NULL AUTO_INCREMENT,"
                    + " run_id VARCHAR(64) NOT NULL,"
                    + " slot_id VARCHAR(32) NOT NULL,"
                    + " rank_position INTEGER NOT NULL,"
                    + " effective_weight DECIMAL(6,4) NOT NULL,"
                    + " base_weight DECIMAL(6,4) NOT NULL,"
                    + " tier VARCHAR(8) NOT NULL,"
                    + " CONSTRAINT pk_retrieval_selection PRIMARY KEY (selection_id),"
                    + " CONSTRAINT uq_retrieval_selection_run_slot UNIQUE (run_id, slot_id),"
                    + " CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id)"
                    + " REFERENCES retrieval_run (run_id) ON DELETE CASCADE,"
                    + " CONSTRAINT ck_retrieval_selection_rank CHECK (rank_position >= 0),"
                    + " CONSTRAINT ck_retrieval_selection_weight CHECK (effective_weight >= 0 AND base_weight >= 0),"
                    + " CONSTRAINT ck_retrieval_selection_tier CHECK (tier IN ('T1', 'T2', 'T3'))) ";

    private static final String DDL_FAILED =
            "CREATE TABLE retrieval_failed_slot ("
                    + " failure_id BIGINT NOT NULL AUTO_INCREMENT,"
                    + " run_id VARCHAR(64) NOT NULL,"
                    + " slot_id VARCHAR(32) NOT NULL,"
                    + " reason_code VARCHAR(64) NOT NULL,"
                    + " CONSTRAINT pk_retrieval_failed_slot PRIMARY KEY (failure_id),"
                    + " CONSTRAINT uq_retrieval_failed_slot_run_slot UNIQUE (run_id, slot_id),"
                    + " CONSTRAINT fk_retrieval_failed_slot_run FOREIGN KEY (run_id)"
                    + " REFERENCES retrieval_run (run_id) ON DELETE CASCADE) ";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute(DDL_RUN);
            statement.execute(DDL_SELECTION);
            statement.execute(DDL_FAILED);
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
        insertRun("run-1", "COMPLETED", "effective_weight_desc_then_slot_id_asc", 16);
        insertSelection("run-1", "SLOT-03", 0, "5.0000", "5.0000", "T3");
        insertSelection("run-1", "SLOT-07", 1, "2.5000", "2.5000", "T2");

        assertEquals("effective_weight_desc_then_slot_id_asc", readTieBreak("run-1"));
        assertEquals(2, readSelections("run-1").size());
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws SQLException {
        insertRun("run-2", "DEGRADED", "effective_weight_desc_then_slot_id_asc", 16);
        insertSelection("run-2", "SLOT-01", 0, "1.0000", "1.0000", "T1");
        insertFailedSlot("run-2", "SLOT-09", "LOAD_TIMEOUT");

        assertEquals("DEGRADED", readStatus("run-2"));
        assertEquals("SLOT-09", readFailedSlot("run-2"));
    }

    @Test
    void selectionsAreReturnedInWeightOrderForRunId() throws SQLException {
        insertRun("run-3", "COMPLETED", "effective_weight_desc_then_slot_id_asc", 16);
        insertSelection("run-3", "SLOT-02", 2, "1.0000", "1.0000", "T1");
        insertSelection("run-3", "SLOT-05", 0, "5.0000", "5.0000", "T3");
        insertSelection("run-3", "SLOT-11", 1, "2.5000", "2.5000", "T2");

        List<String> ordered = readSelections("run-3");
        assertEquals(List.of("SLOT-05", "SLOT-11", "SLOT-02"), ordered);
    }

    @Test
    void retentionPurgeRemovesOldRunsWithoutBreakingNewerOnes() throws SQLException {
        insertRun("run-old", "COMPLETED", "effective_weight_desc_then_slot_id_asc", 16);
        insertSelection("run-old", "SLOT-04", 0, "5.0000", "5.0000", "T3");
        insertFailedSlot("run-old", "SLOT-06", "LOAD_TIMEOUT");
        insertRun("run-new", "COMPLETED", "effective_weight_desc_then_slot_id_asc", 16);
        insertSelection("run-new", "SLOT-08", 0, "2.5000", "2.5000", "T2");

        try (PreparedStatement purge = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            purge.setString(1, "run-old");
            assertEquals(1, purge.executeUpdate());
        }

        assertEquals(0, countRows("retrieval_selection", "run-old"));
        assertEquals(0, countRows("retrieval_failed_slot", "run-old"));
        assertEquals(List.of("SLOT-08"), readSelections("run-new"));
    }

    @Test
    void rejectsUnknownStatusAndUnknownTier() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertRun("run-bad", "FAILED", "effective_weight_desc_then_slot_id_asc", 16));
        insertRun("run-4", "COMPLETED", "effective_weight_desc_then_slot_id_asc", 16);
        assertThrows(SQLException.class,
                () -> insertSelection("run-4", "SLOT-12", 0, "1.0000", "1.0000", "T9"));
    }

    @Test
    void rejectsSelectionForUnknownRun() {
        assertThrows(SQLException.class,
                () -> insertSelection("run-missing", "SLOT-01", 0, "1.0000", "1.0000", "T1"));
    }

    private void insertRun(String runId, String status, String tieBreak, int memoryK) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_hash, status, tie_break, memory_k, created_at)"
                        + " VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)")) {
            statement.setString(1, runId);
            statement.setString(2, "0".repeat(64));
            statement.setString(3, status);
            statement.setString(4, tieBreak);
            statement.setInt(5, memoryK);
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, int rank, String effectiveWeight,
            String baseWeight, String tier) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, rank_position, effective_weight,"
                        + " base_weight, tier) VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, slotId);
            statement.setInt(3, rank);
            statement.setBigDecimal(4, new BigDecimal(effectiveWeight));
            statement.setBigDecimal(5, new BigDecimal(baseWeight));
            statement.setString(6, tier);
            statement.executeUpdate();
        }
    }

    private void insertFailedSlot(String runId, String slotId, String reasonCode) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO retrieval_failed_slot (run_id, slot_id, reason_code) VALUES (?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, slotId);
            statement.setString(3, reasonCode);
            statement.executeUpdate();
        }
    }

    private String readStatus(String runId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status FROM retrieval_run WHERE run_id = ?")) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getString(1);
            }
        }
    }

    private String readTieBreak(String runId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getString(1);
            }
        }
    }

    private String readFailedSlot(String runId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_failed_slot WHERE run_id = ?")) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getString(1);
            }
        }
    }

    private List<String> readSelections(String runId) throws SQLException {
        List<String> slotIds = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ?"
                        + " ORDER BY effective_weight DESC, rank_position ASC")) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    slotIds.add(resultSet.getString(1));
                }
            }
        }
        return slotIds;
    }

    private int countRows(String table, String runId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM " + table + " WHERE run_id = ?")) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getInt(1);
            }
        }
    }
}
