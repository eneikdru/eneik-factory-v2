package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the retrieval audit migration
 * (V20261129223429786__create_retrieval_audit_schema.sql).
 *
 * <p>Runs against an in-memory H2 database in MySQL compatibility mode so the
 * migration text is exercised as written, without a live server. The test
 * asserts the acceptance criteria that are schema-observable: selections are
 * stored with effective weight and tie-break, a degraded run is representable
 * without being marked failed, weight-ordered reads by run id work, and a
 * retention purge of an old run does not disturb newer runs.
 */
class RetrievalAuditSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223429786__create_retrieval_audit_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_audit;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            for (String ddl : migrationStatements()) {
                statement.execute(ddl);
            }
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
    void storesSelectionWithEffectiveWeightAndTieBreak() throws SQLException {
        insertRun("run-1", false, null);
        insertSelection("run-1", "SLOT-03", "ENT-007", "5.0000", "weight-desc", 1);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                             + "WHERE run_id = 'run-1'")) {
            assertTrue(rs.next());
            assertEquals("SLOT-03", rs.getString("slot_id"));
            assertEquals(0, new java.math.BigDecimal("5.0000")
                    .compareTo(rs.getBigDecimal("effective_weight")));
            assertEquals("weight-desc", rs.getString("tie_break"));
        }
    }

    @Test
    void degradedRunIsRepresentableWithoutBeingFailed() throws SQLException {
        insertRun("run-2", true, "slot SLOT-11 failed to load");
        insertSlotFailure("run-2", "SLOT-11", "load timeout");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT degraded, degraded_reason FROM retrieval_run WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertTrue(rs.getBoolean("degraded"));
            assertEquals("slot SLOT-11 failed to load", rs.getString("degraded_reason"));
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id FROM retrieval_slot_failure WHERE run_id = 'run-2'")) {
            assertTrue(rs.next());
            assertEquals("SLOT-11", rs.getString("slot_id"));
        }
    }

    @Test
    void degradedRunRequiresReason() {
        assertThrows(SQLException.class, () -> insertRun("run-3", true, null));
    }

    @Test
    void selectionsForRunAreReturnedInWeightOrder() throws SQLException {
        insertRun("run-4", false, null);
        insertSelection("run-4", "SLOT-01", "ENT-001", "1.0000", "weight-desc", 3);
        insertSelection("run-4", "SLOT-02", "ENT-002", "5.0000", "weight-desc", 1);
        insertSelection("run-4", "SLOT-03", "ENT-003", "2.5000", "weight-desc", 2);

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT slot_id FROM retrieval_selection WHERE run_id = 'run-4' "
                             + "ORDER BY effective_weight DESC, selection_rank ASC")) {
            assertTrue(rs.next());
            assertEquals("SLOT-02", rs.getString("slot_id"));
            assertTrue(rs.next());
            assertEquals("SLOT-03", rs.getString("slot_id"));
            assertTrue(rs.next());
            assertEquals("SLOT-01", rs.getString("slot_id"));
        }
    }

    @Test
    void retentionPurgeOfOldRunKeepsNewerRunsIntact() throws SQLException {
        insertRun("run-old", false, null);
        insertSelection("run-old", "SLOT-01", "ENT-001", "1.0000", "weight-desc", 1);
        insertRun("run-new", false, null);
        insertSelection("run-new", "SLOT-02", "ENT-002", "5.0000", "weight-desc", 1);

        try (Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM retrieval_run WHERE run_id = 'run-old'");
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS c FROM retrieval_selection WHERE run_id = 'run-old'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt("c"));
        }

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) AS c FROM retrieval_selection WHERE run_id = 'run-new'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt("c"));
        }
    }

    @Test
    void selectionRequiresExistingRun() {
        assertThrows(SQLException.class,
                () -> insertSelection("missing-run", "SLOT-01", "ENT-001", "1.0000", "weight-desc", 1));
    }

    private void insertRun(String runId, boolean degraded, String reason) throws SQLException {
        String sql = "INSERT INTO retrieval_run (run_id, started_at, completed_at, degraded, degraded_reason) "
                + "VALUES ('" + runId + "', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, "
                + (degraded ? "TRUE" : "FALSE") + ", "
                + (reason == null ? "NULL" : "'" + reason + "'") + ")";
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void insertSelection(String runId, String slotId, String entityId, String weight,
                                 String tieBreak, int rank) throws SQLException {
        String sql = "INSERT INTO retrieval_selection "
                + "(run_id, slot_id, entity_id, effective_weight, tie_break, selection_rank) "
                + "VALUES ('" + runId + "', '" + slotId + "', '" + entityId + "', "
                + weight + ", '" + tieBreak + "', " + rank + ")";
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void insertSlotFailure(String runId, String slotId, String reason) throws SQLException {
        String sql = "INSERT INTO retrieval_slot_failure (run_id, slot_id, failure_reason) "
                + "VALUES ('" + runId + "', '" + slotId + "', '" + reason + "')";
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static java.util.List<String> migrationStatements() throws IOException {
        String raw;
        try (InputStream in = RetrievalAuditSchemaMigrationTest.class
                .getClassLoader().getResourceAsStream(MIGRATION)) {
            if (in == null) {
                throw new IOException("Migration not found on classpath: " + MIGRATION);
            }
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        java.util.List<String> statements = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : raw.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                statements.add(current.toString());
                current.setLength(0);
            }
        }
        return statements;
    }
}
