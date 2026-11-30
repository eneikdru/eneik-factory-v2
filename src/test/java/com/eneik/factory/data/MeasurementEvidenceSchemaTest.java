package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Contract test for the measurement evidence schema migration.
 *
 * <p>Asserts that the migration file exists under the orchestrator-reserved
 * version and that it defines the tables and constraints the acceptance
 * criteria depend on. This is a static contract check: it does not require a
 * live database, so it runs deterministically in CI.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private static String readMigration() throws IOException {
        try (InputStream in = MeasurementEvidenceSchemaTest.class
                .getClassLoader().getResourceAsStream(MIGRATION_PATH)) {
            assertNotNull(in, "migration file must be on the classpath: " + MIGRATION_PATH);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDefinesRequiredTables() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        List<String> requiredTables = List.of(
                "configuration_window",
                "task_identity",
                "pool_dispatch_evidence",
                "ab_run_evidence");
        for (String table : requiredTables) {
            assertTrue(sql.contains("create table if not exists " + table),
                    "migration must create table " + table);
        }
    }

    @Test
    void dispatchEvidenceStoresWorkerDurationOutcomeAndConfiguration() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        int start = sql.indexOf("create table if not exists pool_dispatch_evidence");
        assertTrue(start >= 0, "pool_dispatch_evidence table must be defined");
        int end = sql.indexOf(");", start);
        assertTrue(end > start, "pool_dispatch_evidence definition must be terminated");
        String block = sql.substring(start, end);

        assertTrue(block.contains("worker_id"), "dispatch evidence must store worker id");
        assertTrue(block.contains("duration_millis"), "dispatch evidence must store duration");
        assertTrue(block.contains("outcome"), "dispatch evidence must store outcome");
        assertTrue(block.contains("configuration_version"),
                "dispatch evidence must store the configuration version in force");
    }

    @Test
    void abEvidenceSharesCorrelationIdAndTaskInputReference() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        int start = sql.indexOf("create table if not exists ab_run_evidence");
        assertTrue(start >= 0, "ab_run_evidence table must be defined");
        int end = sql.indexOf(");", start);
        assertTrue(end > start, "ab_run_evidence definition must be terminated");
        String block = sql.substring(start, end);

        assertTrue(block.contains("correlation_id"),
                "A/B evidence must be keyed by correlation id");
        assertTrue(block.contains("task_input_ref"),
                "A/B evidence must reference the identical task input");
        assertTrue(block.contains("unique (correlation_id, arm)"),
                "each arm may appear at most once per correlation id");
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("foreign key (task_id) references task_identity (task_id)"),
                "dispatch evidence must link attempts to one task identity");
        assertTrue(sql.contains("attempt_number"),
                "dispatch evidence must record the attempt number for requeues");
    }

    @Test
    void calibrationWindowIsQueryable() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        int start = sql.indexOf("create table if not exists configuration_window");
        assertTrue(start >= 0, "configuration_window table must be defined");
        int end = sql.indexOf(");", start);
        assertTrue(end > start, "configuration_window definition must be terminated");
        String block = sql.substring(start, end);

        assertTrue(block.contains("is_complete"),
                "calibration must be able to filter on complete configuration windows");
        assertTrue(block.contains("closed_at"),
                "a complete window must have a closing timestamp");
    }

    @Test
    void migrationIsIdempotentSafe() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertEquals(4, countOccurrences(sql, "create table if not exists"),
                "every table creation must be guarded with IF NOT EXISTS");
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
