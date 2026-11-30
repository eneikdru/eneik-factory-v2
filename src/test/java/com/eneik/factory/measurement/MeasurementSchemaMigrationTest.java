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
 * Focused contract test for the measurement evidence baseline migration.
 *
 * <p>Asserts the DDL contract the acceptance criteria depend on without requiring a live
 * database: the reserved version file exists, defines the three evidence tables, and carries
 * the linkage and guard columns that make the criteria expressible.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223435304__measurement_evidence_baseline.sql";

    private static String ddl;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in =
                MeasurementSchemaMigrationTest.class.getClassLoader().getResourceAsStream(MIGRATION_PATH)) {
            assertNotNull(in, "migration resource must exist on the classpath: " + MIGRATION_PATH);
            ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void migrationUsesReservedVersion() {
        assertTrue(MIGRATION_PATH.contains("V20261129223435304"),
                "migration must use the orchestrator-reserved version");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() {
        assertTrue(ddl.contains("create table dispatch_attempt"), "dispatch_attempt table missing");
        assertTrue(ddl.contains("worker_id"), "worker id column missing");
        assertTrue(ddl.contains("duration_ms"), "duration column missing");
        assertTrue(ddl.contains("outcome"), "outcome column missing");
        assertTrue(ddl.contains("config_version"), "configuration version column missing");
        assertTrue(ddl.contains("status"), "status guard column missing");
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() {
        assertTrue(ddl.contains("create table task_identity"), "task_identity table missing");
        assertTrue(ddl.contains("task_identity_id"), "attempt must reference a task identity");
        assertTrue(ddl.contains("unique (task_identity_id, attempt_no)"),
                "attempts of one task identity must be uniquely numbered");
    }

    @Test
    void abRunStoresBothArmsUnderOneCorrelationId() {
        assertTrue(ddl.contains("create table ab_run"), "ab_run table missing");
        assertTrue(ddl.contains("correlation_id"), "correlation id column missing");
        assertTrue(ddl.contains("task_input_ref"), "task input reference column missing");
        assertTrue(ddl.contains("unique (correlation_id, arm)"),
                "each arm must appear once per correlation id");
    }

    @Test
    void calibrationWindowMarksCompleteness() {
        assertTrue(ddl.contains("create table calibration_window"), "calibration_window table missing");
        assertTrue(ddl.contains("is_complete"), "completeness flag missing");
        assertTrue(ddl.contains("window_start") && ddl.contains("window_end"),
                "window boundaries missing");
    }

    @Test
    void outcomeAndStatusAreConstrainedEnums() {
        assertTrue(ddl.contains("check (outcome in"), "outcome must be constrained");
        assertTrue(ddl.contains("check (status in"), "status must be constrained");
        assertEquals(3, countOccurrences(ddl, "create table "),
                "exactly three evidence tables are expected in this slice");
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
