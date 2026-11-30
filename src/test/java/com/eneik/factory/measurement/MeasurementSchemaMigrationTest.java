package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused contract test for the measurement evidence migration.
 *
 * <p>Asserts the DDL contract required by the acceptance criteria without
 * requiring a live database: the migration file exists under the mandated
 * version, defines both evidence tables exactly once, and carries the columns
 * needed to store worker id, duration, outcome, configuration version,
 * correlation id and task input reference.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_PATH =
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private static String ddl;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in = MeasurementSchemaMigrationTest.class
                .getClassLoader()
                .getResourceAsStream("db/migration/V20261129223435304__create_measurement_evidence_tables.sql")) {
            assertNotNull(in, "migration file must be on the classpath at " + MIGRATION_PATH);
            ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void createsDispatchAttemptTableWithRequiredColumns() {
        assertTrue(ddl.contains("create table dispatch_attempt"), "dispatch_attempt table must be created");
        assertTrue(ddl.contains("worker_id"), "worker id must be stored");
        assertTrue(ddl.contains("duration_ms"), "duration must be stored");
        assertTrue(ddl.contains("outcome"), "outcome must be stored");
        assertTrue(ddl.contains("configuration_version"), "configuration version in force must be stored");
        assertTrue(ddl.contains("task_identity"), "task identity must link requeued attempts");
    }

    @Test
    void createsAbRunTableWithCorrelationAndInputReference() {
        assertTrue(ddl.contains("create table ab_run"), "ab_run table must be created");
        assertTrue(ddl.contains("correlation_id"), "A/B arms must share a correlation id");
        assertTrue(ddl.contains("task_input_ref"), "A/B arms must reference identical task input");
        assertTrue(ddl.contains("unique (correlation_id, arm)"), "each arm may appear once per correlation id");
    }

    @Test
    void tablesAreCreatedExactlyOnce() {
        assertEquals(1, countOccurrences(ddl, "create table dispatch_attempt"),
                "dispatch_attempt must not be re-created");
        assertEquals(1, countOccurrences(ddl, "create table ab_run"),
                "ab_run must not be re-created");
    }

    @Test
    void configurationWindowIndexSupportsCalibrationQueries() {
        assertTrue(ddl.contains("dispatch_attempt_config_window_idx"),
                "calibration must be able to filter by configuration window");
        assertTrue(ddl.contains("ab_run_config_window_idx"),
                "calibration must be able to filter A/B evidence by configuration window");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = haystack.indexOf(needle);
        while (idx >= 0) {
            count++;
            idx = haystack.indexOf(needle, idx + needle.length());
        }
        return count;
    }
}
