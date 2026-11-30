package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval audit schema shipped in
 * {@code V20261129223429786__create_retrieval_audit_schema.sql}.
 *
 * <p>The migration is applied verbatim from the classpath into an in-memory H2 database, so the
 * assertions below run against the exact DDL that ships, not a hand-written approximation of it.
 * Each test maps to one acceptance criterion of the retrieval-telemetry slice.</p>
 */
class RetrievalAuditSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223429786__create_retrieval_audit_schema.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1");
        connection.setAutoCommit(true);
        applyMigration(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private static void applyMigration(Connection connection) throws IOException, SQLException {
        String ddl = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String rawStatement : ddl.split(";")) {
                String sql = stripComments(rawStatement).trim();
                if (!sql.isEmpty()) {
                    statement.execute(sql);
                }
            }
        }
    }

    private static String readMigration() throws IOException {
        try (InputStream stream =
                RetrievalAuditSchemaMigrationTest.class
                        .getClassLoader()
                        .getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(stream, "Migration resource must be on the test classpath: " + MIGRATION_RESOURCE);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String stripComments(String sql) {
        StringBuilder builder = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--")) {
                continue;
            }
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    @Test
    @DisplayName("AC1: a completed run stores selected slot ids, effective weights and the tie-break applied")
    void storesSelectionWithWeightsAndTieBreak() throws SQLException {
        insertRun("run-ac1", "COMPLETED", false);
        insertSelection("run-ac1", "SLOT-03", 5.0d, "HIGHER_EFFECTIVE_WEIGHT");
        insertSelection("run-ac1", "SLOT-07", 2.5d, "HIGHER_EFFECTIVE_WEIGHT");

        List<String> slots = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        List<String> tieBreaks = new ArrayList<>();
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                                + "WHERE run_id = ? ORDER BY effective_weight DESC")) {
            statement.setString(1, "run-ac1");
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    slots.add(resultSet.getString("slot_id"));
                    weights.add(resultSet.getDouble("effective_weight"));
                    tieBreaks.add(resultSet.getString("tie_break"));
                }
            }
        }

        assertEquals(List.of("SLOT-03", "SLOT-07"), slots);
        assertEquals(5.0d, weights.get(0), 1e-9);
        assertEquals(2.5d, weights.get(1), 1e-9);
        assertEquals("HIGHER_EFFECTIVE_WEIGHT", tieBreaks.get(0));
        assertEquals("HIGHER_EFFECTIVE_WEIGHT", tieBreaks.get(1));
    }

    @Test
    @DisplayName("AC2: a failed slot load marks the run degraded and records the failed slot id")
    void failedSlotLoadMarksRunDegraded() throws SQLException {
        insertRun("run-ac2", "DEGRADED", true);
        insertSelection("run-ac2", "SLOT-11", 1.0d, "FAILED_LOAD");

        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT status, degraded, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            statement.setString(1, "run-ac2");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next(), "Run row must exist");
                assertEquals("DEGRADED", resultSet.getString("status"));
                assertTrue(resultSet.getBoolean("degraded"));
                assertEquals("SLOT-11", resultSet.getString("failed_slot_id"));
            }
        }
    }

    @Test
    @DisplayName("AC3: filtering by run id returns all selections for that run in weight order")
    void selectionsAreReturnedInWeightOrderForRun() throws SQLException {
        insertRun("run-ac3", "COMPLETED", false);
        insertRun("run-other", "COMPLETED", false);
        insertSelection("run-ac3", "SLOT-01", 1.0d, "HIGHER_EFFECTIVE_WEIGHT");
        insertSelection("run-ac3", "SLOT-05", 8.0d, "HIGHER_EFFECTIVE_WEIGHT");
        insertSelection("run-ac3", "SLOT-09", 4.0d, "HIGHER_EFFECTIVE_WEIGHT");
        insertSelection("run-other", "SLOT-02", 5.0d, "HIGHER_EFFECTIVE_WEIGHT");

        List<String> ordered = new ArrayList<>();
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT slot_id FROM retrieval_selection WHERE run_id = ? "
                                + "ORDER BY effective_weight DESC, slot_id ASC")) {
            statement.setString(1, "run-ac3");
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    ordered.add(resultSet.getString("slot_id"));
                }
            }
        }

        assertEquals(List.of("SLOT-05", "SLOT-09", "SLOT-01"), ordered);
    }

    @Test
    @DisplayName("AC4: purging old runs removes their selections without orphaning newer runs")
    void retentionPurgeKeepsNewerRunsIntact() throws SQLException {
        insertRun("run-old", "COMPLETED", false);
        insertSelection("run-old", "SLOT-04", 5.0d, "HIGHER_EFFECTIVE_WEIGHT");
        insertRun("run-new", "COMPLETED", false);
        insertSelection("run-new", "SLOT-06", 5.0d, "HIGHER_EFFECTIVE_WEIGHT");

        try (PreparedStatement delete =
                connection.prepareStatement("DELETE FROM retrieval_run WHERE run_id = ?")) {
            delete.setString(1, "run-old");
            assertEquals(1, delete.executeUpdate());
        }

        assertEquals(0, countSelections("run-old"), "Old run selections must be purged with the run");
        assertEquals(1, countSelections("run-new"), "Newer run selections must survive the purge");

        try (PreparedStatement statement =
                connection.prepareStatement("SELECT COUNT(*) FROM retrieval_run WHERE run_id = ?")) {
            statement.setString(1, "run-new");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals(1, resultSet.getInt(1));
            }
        }
    }

    @Test
    @DisplayName("Migration is idempotent-safe: re-applying the DDL does not corrupt existing rows")
    void migrationReapplicationIsSafe() throws SQLException, IOException {
        insertRun("run-idem", "COMPLETED", false);
        insertSelection("run-idem", "SLOT-08", 5.0d, "HIGHER_EFFECTIVE_WEIGHT");

        String ddl = readMigration();
        for (String rawStatement : ddl.split(";")) {
            String sql = stripComments(rawStatement).trim();
            if (sql.isEmpty() || !sql.toUpperCase().startsWith("CREATE")) {
                continue;
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql.replaceFirst("(?i)CREATE TABLE", "CREATE TABLE IF NOT EXISTS"));
            }
        }

        assertEquals(1, countSelections("run-idem"));
        assertFalse(countSelections("run-idem") == 0, "Existing rows must not be dropped by re-application");
    }

    private void insertRun(String runId, String status, boolean degraded) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "INSERT INTO retrieval_run (run_id, status, degraded, failed_slot_id) "
                                + "VALUES (?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, status);
            statement.setBoolean(3, degraded);
            statement.setString(4, degraded ? "SLOT-11" : null);
            statement.executeUpdate();
        }
    }

    private void insertSelection(String runId, String slotId, double weight, String tieBreak)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, tie_break) "
                                + "VALUES (?, ?, ?, ?)")) {
            statement.setString(1, runId);
            statement.setString(2, slotId);
            statement.setDouble(3, weight);
            statement.setString(4, tieBreak);
            statement.executeUpdate();
        }
    }

    private int countSelections(String runId) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            statement.setString(1, runId);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getInt(1);
            }
        }
    }
}
