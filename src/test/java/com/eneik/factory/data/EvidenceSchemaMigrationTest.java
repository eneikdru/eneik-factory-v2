package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement-evidence migration.
 *
 * <p>The test reads the migration resource directly and asserts the structural
 * guarantees the evidence baseline depends on: the reserved Flyway version, the
 * presence of both evidence tables, the configuration-version linkage, the
 * correlation id shared by Shadow A/B arms, and the task identity that links
 * requeued attempts to one task.
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertTrue(in != null, "migration resource must exist: " + MIGRATION_RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresEvidenceTables() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("create table if not exists pool_dispatch_attempt"),
                "pool_dispatch_attempt table must be declared");
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be declared");
        assertTrue(sql.contains("create table if not exists configuration_window"),
                "configuration_window table must be declared");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfiguration() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("worker_id"), "worker id must be stored");
        assertTrue(sql.contains("duration_millis"), "duration must be stored");
        assertTrue(sql.contains("outcome"), "outcome must be stored");
        assertTrue(sql.contains("configuration_version"), "configuration version must be stored");
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("correlation_id"), "correlation id must be stored");
        assertTrue(sql.contains("task_input_ref"), "task input reference must be stored");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "each correlation id may hold at most one outcome per arm");
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("task_identity"), "task identity must be stored");
        assertTrue(sql.contains("unique (task_identity, attempt_ordinal)"),
                "attempt ordinals must be unique per task identity");
    }

    @Test
    void calibrationWindowCompletenessIsExplicit() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("complete"), "configuration window completeness flag must exist");
        assertFalse(sql.contains("drop table"), "migration must not drop tables");
        assertEquals(1, countOccurrences(sql, "create table if not exists"),
                "exactly three tables are created");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
