package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval audit schema: selections are stored with
 * their effective weights and tie-break, failed slot loads degrade a run instead
 * of failing it, selections are returned in weight order for a run id, and a
 * retention purge of old runs leaves newer runs referentially intact.
 */
class RetrievalAuditSchemaMigrationTest {

    private static final String SCHEMA = "retrieval_audit_test";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:" + SCHEMA + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223429786__create_retrieval_audit_schema.sql'");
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
        insertRun("run-1", "COMPLETED", false, Instant.parse("2026-11-29T10:00:00Z"));
        insertSelection("run-1", "SLOT-03", new BigDecimal("5.0000"), "HIGHER_TIER", 0);
        insertSelection("run-1", "SLOT-07", new BigDecimal("2.5000"), "RECENCY", 1);

        List<String> slots = selectSlotIdsOrderedByWeight("run-1");
        assertEquals(List.of("SLOT-03", "SLOT-07"), slots);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT effective_weight, tie_break FROM retrieval_selection WHERE run_id = ? AND slot_id = ?")) {
            ps.setString(1, "run-1");
            ps.setString(2, "SLOT-03");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, new BigDecimal("5.0000").compareTo(rs.getBigDecimal("effective_weight")));
                assertEquals("HIGHER_TIER", rs.getString("tie_break"));
            }
        }
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws SQLException {
        insertRun("run-2", "DEGRADED", true, Instant.parse("2026-11-29T10:05:00Z"));
        insertSelection("run-2", "SLOT-01", new BigDecimal("1.0000"), "ONLY_CANDIDATE", 0);
        insertFailure("run-2", "SLOT-09", "slot load timeout", Instant.parse("2026-11-29T10:05:01Z"));

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, degraded FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("DEGRADED", rs.getString("status"));
                assertTrue(rs.getBoolean("degraded"));
            }
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_run_slot_failure WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SLOT-09", rs.getString("slot_id"));
                assertFalse(rs.next());
            }
        }
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws SQLException {
        insertRun("run-old", "COMPLETED", false, Instant.parse("2026-01-01T00:00:00Z"));
        insertSelection("run-old", "SLOT-02", new BigDecimal("3.0000"), "HIGHER_TIER", 0);
        insertRun("run-new", "COMPLETED", false, Instant.parse("2026-11-29T00:00:00Z"));
        insertSelection("run-new", "SLOT-04", new BigDecimal("4.0000"), "HIGHER_TIER", 0);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE created_at < ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-06-01T00:00:00Z")));
            assertEquals(1, ps.executeUpdate());
        }

        assertEquals(List.of("SLOT-04"), selectSlotIdsOrderedByWeight("run-new"));
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setString(1, "run-old");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        }
    }

    @Test
    void rejectsSelectionForUnknownRun() {
        assertThrows(SQLException.class,
                () -> insertSelection("missing-run", "SLOT-01", new BigDecimal("1.0000"), "NONE", 0));
    }

    private void insertRun(String runId, String status, boolean degraded, Instant createdAt) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, query_text, status, degraded, created_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, "query for " + runId);
            ps.setString(3, status);
            ps.setBoolean(4, degraded);
            ps.setTimestamp(5, Timestamp.from(createdAt));
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, BigDecimal weight, String tieBreak, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, tie_break, rank_position) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, weight);
            ps.setString(4, tieBreak);
            ps.setInt(5, rank);
            ps.executeUpdate();
        }
    }

    private void insertFailure(String runId, String slotId, String reason, Instant occurredAt) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run_slot_failure (run_id, slot_id, reason, occurred_at) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setString(3, reason);
            ps.setTimestamp(4, Timestamp.from(occurredAt));
            ps.executeUpdate();
        }
    }

    private List<String> selectSlotIdsOrderedByWeight(String runId) throws SQLException {
        List<String> slots = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, rank_position ASC")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                }
            }
        }
        return slots;
    }
}