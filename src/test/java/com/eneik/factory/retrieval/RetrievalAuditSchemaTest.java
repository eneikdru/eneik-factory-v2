package com.eneik.factory.retrieval;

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
 * migration's constraints and ordering guarantees are exercised without a live
 * PostgreSQL instance. The migration file itself is applied verbatim.
 */
class RetrievalAuditSchemaTest {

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
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)));
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statement.execute(trimmed);
            }
        }
    }

    private long insertRun(String runKey, String status, String failedSlotId, String tieBreak)
            throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_key, query_text, status, failed_slot_id, tie_break) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement statement =
                connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, runKey);
            statement.setString(2, "query for " + runKey);
            statement.setString(3, status);
            statement.setString(4, failedSlotId);
            statement.setString(5, tieBreak);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                assertTrue(keys.next(), "generated run id expected");
                return keys.getLong(1);
            }
        }
    }

    private void insertSelection(long runId, String slotId, String weight, int rank)
            throws SQLException {
        String sql = "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, rank_position) "
                + "VALUES (?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, runId);
            statement.setString(2, slotId);
            statement.setBigDecimal(3, new BigDecimal(weight));
            statement.setInt(4, rank);
            statement.executeUpdate();
        }
    }

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() throws Exception {
        long runId = insertRun("run-1", "COMPLETED", null, "SLOT_ID_ASC");
        insertSelection(runId, "SLOT-03", "5.0000", 1);
        insertSelection(runId, "SLOT-07", "2.5000", 2);

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection s "
                        + "JOIN retrieval_run r ON r.id = s.run_id WHERE r.run_key = ? "
                        + "ORDER BY s.effective_weight DESC, s.slot_id ASC")) {
            statement.setString(1, "run-1");
            try (ResultSet rows = statement.executeQuery()) {
                List<String> slots = new ArrayList<>();
                List<BigDecimal> weights = new ArrayList<>();
                String tieBreak = null;
                while (rows.next()) {
                    slots.add(rows.getString("slot_id"));
                    weights.add(rows.getBigDecimal("effective_weight"));
                    tieBreak = rows.getString("tie_break");
                }
                assertEquals(List.of("SLOT-03", "SLOT-07"), slots);
                assertEquals(0, new BigDecimal("5.0000").compareTo(weights.get(0)));
                assertEquals(0, new BigDecimal("2.5000").compareTo(weights.get(1)));
                assertEquals("SLOT_ID_ASC", tieBreak);
            }
        }
    }

    @Test
    void degradedRunRecordsFailedSlot() throws Exception {
        long runId = insertRun("run-2", "DEGRADED", "SLOT-11", "WEIGHT_DESC");
        insertSelection(runId, "SLOT-01", "1.0000", 1);

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status, failed_slot_id FROM retrieval_run WHERE id = ?")) {
            statement.setLong(1, runId);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertEquals("DEGRADED", rows.getString("status"));
                assertEquals("SLOT-11", rows.getString("failed_slot_id"));
            }
        }
    }

    @Test
    void degradedRunWithoutFailedSlotIsRejected() {
        assertThrows(SQLException.class,
                () -> insertRun("run-3", "DEGRADED", null, "WEIGHT_DESC"));
    }

    @Test
    void unknownStatusIsRejected() {
        assertThrows(SQLException.class,
                () -> insertRun("run-4", "PENDING", null, "WEIGHT_DESC"));
    }

    @Test
    void duplicateSlotInSameRunIsRejected() throws Exception {
        long runId = insertRun("run-5", "COMPLETED", null, "WEIGHT_DESC");
        insertSelection(runId, "SLOT-02", "5.0000", 1);
        assertThrows(SQLException.class, () -> insertSelection(runId, "SLOT-02", "4.0000", 2));
    }

    @Test
    void selectionWithoutRunIsRejected() {
        assertThrows(SQLException.class, () -> insertSelection(999_999L, "SLOT-04", "5.0000", 1));
    }

    @Test
    void retentionPurgeKeepsNewerRunsIntact() throws Exception {
        long oldRun = insertRun("run-old", "COMPLETED", null, "WEIGHT_DESC");
        insertSelection(oldRun, "SLOT-05", "5.0000", 1);
        long newRun = insertRun("run-new", "COMPLETED", null, "WEIGHT_DESC");
        insertSelection(newRun, "SLOT-06", "5.0000", 1);

        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_key = ?")) {
            statement.setString(1, "run-old");
            assertEquals(1, statement.executeUpdate());
        }

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            statement.setLong(1, oldRun);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1), "cascade must remove orphaned selections");
            }
        }

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            statement.setLong(1, newRun);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1), "newer run must survive the purge");
            }
        }
    }
}
