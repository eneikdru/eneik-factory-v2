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
 * Focused schema test for the retrieval audit tables created by
 * V20261129223429786__create_retrieval_audit_schema.sql.
 *
 * <p>Runs against an in-memory H2 database in MySQL compatibility mode so the
 * migration DDL is exercised as written, without requiring a live server.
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
                String ddl = stripComments(raw).trim();
                if (!ddl.isEmpty()) {
                    statement.execute(ddl);
                }
            }
        }
    }

    private static String stripComments(String sql) {
        StringBuilder out = new StringBuilder();
        for (String line : sql.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--")) {
                continue;
            }
            out.append(line).append('\n');
        }
        return out.toString();
    }

    private void insertRun(String runId, boolean degraded, String failedSlotId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, started_at, completed_at, degraded, failed_slot_id) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setTimestamp(2, Timestamp.from(Instant.parse("2026-11-29T22:34:29Z")));
            ps.setTimestamp(3, Timestamp.from(Instant.parse("2026-11-29T22:34:30Z")));
            ps.setBoolean(4, degraded);
            ps.setString(5, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, String weight, String tieBreak)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection "
                        + "(run_id, slot_id, effective_weight, tie_break, selected_at) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, new BigDecimal(weight));
            ps.setString(4, tieBreak);
            ps.setTimestamp(5, Timestamp.from(Instant.parse("2026-11-29T22:34:30Z")));
            ps.executeUpdate();
        }
    }

    @Test
    void storesSelectedSlotIdsWithEffectiveWeightsAndTieBreak() throws Exception {
        insertRun("run-1", false, null);
        insertSelection("run-1", "SLOT-03", "5.0000", "HIGHER_TIER");
        insertSelection("run-1", "SLOT-07", "2.5000", "LEXICOGRAPHIC");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                        + "WHERE run_id = ? ORDER BY effective_weight DESC, slot_id")) {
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
                assertEquals(0, new BigDecimal("5.0000").compareTo(weights.get(0)));
                assertEquals(0, new BigDecimal("2.5000").compareTo(weights.get(1)));
                assertEquals(List.of("HIGHER_TIER", "LEXICOGRAPHIC"), tieBreaks);
            }
        }
    }

    @Test
    void failedSlotLoadMarksRunDegradedRatherThanFailed() throws Exception {
        insertRun("run-2", true, "SLOT-11");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT degraded, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-2");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertTrue(rs.getBoolean("degraded"));
                assertEquals("SLOT-11", rs.getString("failed_slot_id"));
            }
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(SQLException.class, () -> insertRun("run-3", true, null));
    }

    @Test
    void retentionPurgeOfOldRunsKeepsNewerRunsIntact() throws Exception {
        insertRun("run-old", false, null);
        insertSelection("run-old", "SLOT-01", "1.0000", "LEXICOGRAPHIC");
        insertRun("run-new", false, null);
        insertSelection("run-new", "SLOT-02", "5.0000", "HIGHER_TIER");

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE started_at < ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-11-29T22:34:29.500Z")));
            assertEquals(1, ps.executeUpdate());
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-old'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = 'run-new'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void selectionForUnknownRunIsRejected() {
        assertThrows(SQLException.class,
                () -> insertSelection("run-missing", "SLOT-01", "1.0000", "LEXICOGRAPHIC"));
    }

    @Test
    void duplicateSlotWithinRunIsRejected() throws Exception {
        insertRun("run-4", false, null);
        insertSelection("run-4", "SLOT-05", "5.0000", "HIGHER_TIER");
        assertThrows(SQLException.class,
                () -> insertSelection("run-4", "SLOT-05", "2.5000", "LEXICOGRAPHIC"));
    }

    @Test
    void negativeEffectiveWeightIsRejected() throws Exception {
        insertRun("run-5", false, null);
        assertThrows(SQLException.class,
                () -> insertSelection("run-5", "SLOT-09", "-1.0000", "LEXICOGRAPHIC"));
    }

    @Test
    void nonDegradedRunCannotCarryFailedSlot() {
        assertThrows(SQLException.class, () -> insertRun("run-6", false, "SLOT-04"));
    }

    @Test
    void runIsNotMarkedDegradedByDefault() throws Exception {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, started_at) VALUES (?, ?)")) {
            ps.setString(1, "run-7");
            ps.setTimestamp(2, Timestamp.from(Instant.parse("2026-11-29T22:34:29Z")));
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT degraded FROM retrieval_run WHERE run_id = ?")) {
            ps.setString(1, "run-7");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertFalse(rs.getBoolean("degraded"));
            }
        }
    }
}
