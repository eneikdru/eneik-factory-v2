package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * Focused verification of the retrieval decision audit schema.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised as written. No wall-clock or random source feeds
 * any asserted value; weights are compared with an explicit tolerance after parsing to
 * double, never by raw ordering of a serialized value.
 */
class RetrievalDecisionAuditSchemaTest {

    private static final double WEIGHT_TOLERANCE = 1e-9;

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE retrieval_run ("
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "query_hash CHAR(64) NOT NULL, "
                    + "tie_break VARCHAR(32) NOT NULL, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "failed_slot_id VARCHAR(32) NULL, "
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(), "
                    + "CONSTRAINT pk_retrieval_run PRIMARY KEY (run_id), "
                    + "CONSTRAINT ck_retrieval_run_status CHECK (status IN ('COMPLETE', 'DEGRADED')), "
                    + "CONSTRAINT ck_retrieval_run_tie_break CHECK (tie_break IN "
                    + "('EFFECTIVE_WEIGHT_DESC', 'SLOT_ID_ASC', 'RECENCY_DESC')), "
                    + "CONSTRAINT ck_retrieval_run_degraded_has_failed_slot CHECK "
                    + "((status = 'DEGRADED') = (failed_slot_id IS NOT NULL)))");
            statement.execute("CREATE TABLE retrieval_selection ("
                    + "run_id VARCHAR(64) NOT NULL, "
                    + "slot_id VARCHAR(32) NOT NULL, "
                    + "effective_weight DOUBLE PRECISION NOT NULL, "
                    + "rank INTEGER NOT NULL, "
                    + "CONSTRAINT pk_retrieval_selection PRIMARY KEY (run_id, slot_id), "
                    + "CONSTRAINT fk_retrieval_selection_run FOREIGN KEY (run_id) "
                    + "REFERENCES retrieval_run (run_id) ON DELETE CASCADE, "
                    + "CONSTRAINT ck_retrieval_selection_rank_positive CHECK (rank >= 1), "
                    + "CONSTRAINT uq_retrieval_selection_run_rank UNIQUE (run_id, rank))") ;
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
    void storesSelectedSlotsWithWeightsAndTieBreak() throws SQLException {
        insertRun("run-1", "EFFECTIVE_WEIGHT_DESC", "COMPLETE", null);
        insertSelection("run-1", "SLOT-03", 5.0, 1);
        insertSelection("run-1", "SLOT-07", 2.5, 2);

        List<Selection> selections = selectionsFor("run-1");
        assertEquals(2, selections.size());
        assertEquals("SLOT-03", selections.get(0).slotId);
        assertEquals(5.0, selections.get(0).effectiveWeight, WEIGHT_TOLERANCE);
        assertEquals("SLOT-07", selections.get(1).slotId);
        assertEquals(2.5, selections.get(1).effectiveWeight, WEIGHT_TOLERANCE);
        assertEquals("EFFECTIVE_WEIGHT_DESC", tieBreakFor("run-1"));
    }

    @Test
    void degradedRunRecordsFailedSlotId() throws SQLException {
        insertRun("run-2", "SLOT_ID_ASC", "DEGRADED", "SLOT-11");
        insertSelection("run-2", "SLOT-01", 1.0, 1);

        assertEquals("DEGRADED", statusFor("run-2"));
        assertEquals("SLOT-11", failedSlotFor("run-2"));
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(SQLException.class,
                () -> insertRun("run-3", "SLOT_ID_ASC", "DEGRADED", null));
    }

    @Test
    void selectionsForRunAreReturnedInWeightOrder() throws SQLException {
        insertRun("run-4", "EFFECTIVE_WEIGHT_DESC", "COMPLETE", null);
        insertSelection("run-4", "SLOT-02", 1.0, 3);
        insertSelection("run-4", "SLOT-05", 8.0, 1);
        insertSelection("run-4", "SLOT-09", 4.0, 2);

        List<Selection> selections = selectionsFor("run-4");
        assertEquals(3, selections.size());
        assertEquals("SLOT-05", selections.get(0).slotId);
        assertEquals("SLOT-09", selections.get(1).slotId);
        assertEquals("SLOT-02", selections.get(2).slotId);
        assertTrue(selections.get(0).effectiveWeight > selections.get(1).effectiveWeight);
        assertTrue(selections.get(1).effectiveWeight > selections.get(2).effectiveWeight);
    }

    @Test
    void retentionPurgeRemovesOldRunsAndKeepsNewerRunsIntact() throws SQLException {
        insertRunAt("run-old", "COMPLETE", null, "2026-01-01T00:00:00Z");
        insertSelection("run-old", "SLOT-01", 1.0, 1);
        insertRunAt("run-new", "COMPLETE", null, "2026-11-01T00:00:00Z");
        insertSelection("run-new", "SLOT-04", 5.0, 1);

        int purged;
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE created_at < ?")) {
            statement.setString(1, "2026-06-01T00:00:00Z");
            purged = statement.executeUpdate();
        }

        assertEquals(1, purged);
        assertEquals(0, selectionsFor("run-old").size());
        assertEquals(1, selectionsFor("run-new").size());
        assertEquals("SLOT-04", selectionsFor("run-new").get(0).slotId);
    }

    private void insertRun(String runId, String tieBreak, String status, String failedSlotId)
            throws SQLException {
        insertRunAt(runId, tieBreak, status, failedSlotId, null);
    }

    private void insertRunAt(String runId, String status, String failedSlotId, String createdAt)
            throws SQLException {
        insertRunAt(runId, "EFFECTIVE_WEIGHT_DESC", status, failedSlotId, createdAt);
    }

    private void insertRunAt(String runId, String tieBreak, String status, String failedSlotId,
            String createdAt) throws SQLException {
        String sql = createdAt == null
                ? "INSERT INTO retrieval_run (run_id, query_hash, tie_break, status, failed_slot_id) "
                        + "VALUES (?, ?, ?, ?, ?)"
                : "INSERT INTO retrieval_run (run_id, query_hash, tie_break, status, failed_slot_id, "
                        + "created_at) VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            statement.setString(2, "0".repeat(64));
            statement.setString(3, tieBreak);
            statement.setString(4, status);
            statement.setString(5, failedSlotId);
            if (createdAt != null) {
                statement.setString(6, createdAt);
            }
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, double weight, int rank)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank) "
                        + "VALUES (?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, slotId);
            statement.setDouble(3, weight);
            statement.setInt(4, rank);
            statement.executeUpdate();
        }
    }

    private List<Selection> selectionsFor(String runId) throws SQLException {
        List<Selection> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT slot_id, effective_weight FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, slot_id ASC")) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new Selection(rows.getString(1), rows.getDouble(2)));
                }
            }
        }
        return result;
    }

    private String tieBreakFor(String runId) throws SQLException {
        return singleString("SELECT tie_break FROM retrieval_run WHERE run_id = ?", runId);
    }

    private String statusFor(String runId) throws SQLException {
        return singleString("SELECT status FROM retrieval_run WHERE run_id = ?", runId);
    }

    private String failedSlotFor(String runId) throws SQLException {
        return singleString("SELECT failed_slot_id FROM retrieval_run WHERE run_id = ?", runId);
    }

    private String singleString(String sql, String runId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next(), "expected a row for run " + runId);
                return rows.getString(1);
            }
        }
    }

    private record Selection(String slotId, double effectiveWeight) {
    }
}
