package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement evidence baseline migration.
 *
 * <p>Verifies that the migration file exists under the orchestrator-reserved
 * Flyway version and that it declares the tables and the complete-window view
 * required by the evidence baseline slice. This is a static contract check so
 * it runs without a live database in CI.
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must exist: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresDispatchAttemptTable() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE dispatch_attempt"),
                "dispatch_attempt table must be declared");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_millis"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("configuration_version"), "configuration version column required");
    }

    @Test
    void migrationDeclaresAbArmOutcomeTable() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE ab_arm_outcome"),
                "ab_arm_outcome table must be declared");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_reference"), "task input reference column required");
        assertTrue(sql.contains("UNIQUE (correlation_id, arm)"),
                "each arm must be recorded at most once per correlation id");
    }

    @Test
    void migrationDeclaresCompleteConfigurationWindowView() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE VIEW complete_configuration_window"),
                "complete configuration window view must be declared");
    }

    @Test
    void migrationLinksRequeuedAttemptsToOneTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("UNIQUE (task_identity, attempt_number)"),
                "attempts must be uniquely numbered per task identity");
        assertEquals(1, countOccurrences(sql, "task_identity"),
                "task identity must be a single canonical column, not duplicated");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }
}
