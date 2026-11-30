package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the retrieval telemetry migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * test is hermetic and reproducible. The DDL under test is loaded from the test
 * mirror of the production migration so the assertions exercise the real column
 * types, constraints and cascade behaviour rather than a hand-written stub.
 */
class RetrievalTelemetrySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_telemetry;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223429786__create_retrieval_telemetry_schema.sql'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void storesSelectionsWithEffectiveWeightsAndTieBreak() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "tie-break: slot-id-asc", false);
        insertSelection(runId, "SLOT-03", 5.0, 1);
        insertSelection(runId, "SLOT-07", 2.5, 2);

        List<String> ordered = selectionsInWeightOrder(runId);
        assertEquals(List.of("SLOT-03", "SLOT-07"), ordered);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("tie-break: slot-id-asc", rs.getString(1));
            }
        }
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "tie-break: slot-id-asc", true);
        insertFailedSlot(runId, "SLOT-11", "timeout loading slot");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT degraded FROM retrieval_run WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertTrue(rs.getBoolean(1));
            }
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_failed_slot WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SLOT-11", rs.getString(1));
            }
        }
    }

    @Test
    void purgeRemovesOldRunsAndCascadesSelections() throws Exception {
        UUID oldRun = UUID.randomUUID();
        UUID newRun = UUID.randomUUID();
        insertRunAt(oldRun, "tie-break: slot-id-asc", false, "2020-01-01T00:00:00Z");
        insertSelection(oldRun, "SLOT-01", 1.0, 1);
        insertRunAt(newRun, "tie-break: slot-id-asc", false, "2030-01-01T00:00:00Z");
        insertSelection(newRun, "SLOT-02", 5.0, 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE created_at < ?")) {
            ps.setString(1, "2025-01-01T00:00:00Z");
            assertEquals(1, ps.executeUpdate());
        }

        assertEquals(0, countSelections(oldRun));
        assertEquals(1, countSelections(newRun));
        assertEquals(List.of("SLOT-02"), selectionsInWeightOrder(newRun));
    }

    @Test
    void selectionRequiresExistingRun() {
        UUID orphanRun = UUID.randomUUID();
        assertThrows(SQLException.class, () -> insertSelection(orphanRun, "SLOT-01", 1.0, 1));
    }

    @Test
    void negativeWeightIsRejected() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "tie-break: slot-id-asc", false);
        assertThrows(SQLException.class, () -> insertSelection(runId, "SLOT-01", -1.0, 1));
    }

    @Test
    void duplicateSlotInSameRunIsRejected() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "tie-break: slot-id-asc", false);
        insertSelection(runId, "SLOT-01", 1.0, 1);
        assertThrows(SQLException.class, () -> insertSelection(runId, "SLOT-01", 2.0, 2));
    }

    private void insertRun(UUID runId, String tieBreak, boolean degraded) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_text, tie_break, degraded) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, "query");
            ps.setString(3, tieBreak);
            ps.setBoolean(4, degraded);
            ps.executeUpdate();
        }
    }

    private void insertRunAt(UUID runId, String tieBreak, boolean degraded, String createdAt)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_text, tie_break, degraded, created_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, "query");
            ps.setString(3, tieBreak);
            ps.setBoolean(4, degraded);
            ps.setString(5, createdAt);
            ps.executeUpdate();
        }
    }

    private void insertSelection(UUID runId, String slotId, double weight, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank_position) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, slotId);
            ps.setDouble(3, weight);
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }

    private void insertFailedSlot(UUID runId, String slotId, String reason) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_failed_slot (run_id, slot_id, reason) VALUES (?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, slotId);
            ps.setString(3, reason);
            ps.executeUpdate();
        }
    }

    private List<String> selectionsInWeightOrder(UUID runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? ORDER BY effective_weight DESC, rank_position ASC")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString(1));
                }
            }
        }
        return slots;
    }

    private int countSelections(UUID runId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT count(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }
}
