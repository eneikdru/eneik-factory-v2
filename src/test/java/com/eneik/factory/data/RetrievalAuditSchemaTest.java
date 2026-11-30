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
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is the artifact under test: the DDL is executed verbatim
 * from the classpath, not re-declared in the test.
 */
class RetrievalAuditSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223429786__create_retrieval_decision_audit.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        String sql = new String(
                getClass().getClassLoader().getResourceAsStream(MIGRATION).readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String ddl = raw.trim();
                if (ddl.isEmpty() || ddl.startsWith("--")) {
                    continue;
                }
                statement.execute(ddl);
            }
        }
    }

    private long insertRun(String runKey, String tieBreak, String status, boolean degraded)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_key, query_hash, tie_break, status, degraded) "
                        + "VALUES (?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, runKey);
            ps.setString(2, "a".repeat(64));
            ps.setString(3, tieBreak);
            ps.setString(4, status);
            ps.setBoolean(5, degraded);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                assertTrue(keys.next(), "generated run id expected");
                return keys.getLong(1);
            }
        }
    }

    private void insertSelection(long runId, String slotId, String weight, int rank)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setLong(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, new BigDecimal(weight));
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() throws Exception {
        long runId = insertRun("run-1", "EFFECTIVE_WEIGHT_DESC", "COMPLETED", false);
        insertSelection(runId, "SLOT-03", "5.0000", 1);
        insertSelection(runId, "SLOT-07", "2.5000", 2);
        insertSelection(runId, "SLOT-11", "1.0000", 3);

        List<String> ordered = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                        + "ORDER BY effective_weight DESC, slot_id ASC")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ordered.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("SLOT-03", "SLOT-07", "SLOT-11"), ordered);

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT tie_break FROM retrieval_run WHERE id = ?")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("EFFECTIVE_WEIGHT_DESC", rs.getString(1));
            }
        }
    }

    @Test
    void failedSlotLoadMarksRunDegraded() throws Exception {
        long runId = insertRun("run-2", "SLOT_ID_ASC", "DEGRADED", true);
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_slot_failure (run_id, slot_id, reason) VALUES (?, ?, ?)")) {
            ps.setLong(1, runId);
            ps.setString(2, "SLOT-05");
            ps.setString(3, "slot load timeout");
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT f.slot_id, r.status, r.degraded FROM retrieval_slot_failure f "
                        + "JOIN retrieval_run r ON r.id = f.run_id WHERE f.run_id = ?")) {
            ps.setLong(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("SLOT-05", rs.getString(1));
                assertEquals("DEGRADED", rs.getString(2));
                assertTrue(rs.getBoolean(3));
            }
        }
    }

    @Test
    void degradedFlagMustMatchStatus() throws Exception {
        assertThrows(SQLException.class,
                () -> insertRun("run-3", "SLOT_ID_ASC", "COMPLETED", true));
    }

    @Test
    void selectionIsUniquePerRunAndSlot() throws Exception {
        long runId = insertRun("run-4", "RECENCY_DESC", "COMPLETED", false);
        insertSelection(runId, "SLOT-01", "5.0000", 1);
        assertThrows(SQLException.class, () -> insertSelection(runId, "SLOT-01", "5.0000", 2));
    }

    @Test
    void weightCeilingIsEnforced() throws Exception {
        long runId = insertRun("run-5", "SLOT_ID_ASC", "COMPLETED", false);
        assertThrows(SQLException.class, () -> insertSelection(runId, "SLOT-02", "8.5000", 1));
    }

    @Test
    void purgeRemovesOldRunsWithoutTouchingNewerOnes() throws Exception {
        long oldRun = insertRun("run-old", "SLOT_ID_ASC", "COMPLETED", false);
        insertSelection(oldRun, "SLOT-01", "5.0000", 1);
        long newRun = insertRun("run-new", "SLOT_ID_ASC", "COMPLETED", false);
        insertSelection(newRun, "SLOT-02", "2.5000", 1);

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE id = ?")) {
            ps.setLong(1, oldRun);
            assertEquals(1, ps.executeUpdate());
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setLong(1, oldRun);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "cascade must remove orphaned selections");
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setLong(1, newRun);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1), "newer run must survive the purge");
            }
        }
    }
}
