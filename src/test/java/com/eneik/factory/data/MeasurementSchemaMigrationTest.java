package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused contract test for the measurement-evidence Flyway migration.
 *
 * <p>Verifies the migration file exists under the reserved version, defines the
 * two evidence tables exactly once, and carries the constraints the acceptance
 * criteria depend on (outcome/config columns, correlation-id linkage, single
 * task identity across requeues, complete-window calibration view).
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_FILE =
            "V20261129223435304__create_measurement_evidence_tables.sql";

    private static String sql;

    @BeforeAll
    static void loadMigration() throws IOException {
        Path path = Path.of("src", "main", "resources", "db", "migration", MIGRATION_FILE);
        assertTrue(Files.exists(path), "migration file must exist: " + path);
        sql = Files.readString(path, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void createsDispatchAttemptTableOnce() {
        assertEquals(1, countOccurrences(sql, "create table dispatch_attempt"),
                "dispatch_attempt must be created exactly once");
    }

    @Test
    void createsAbRunTableOnce() {
        assertEquals(1, countOccurrences(sql, "create table ab_run"),
                "ab_run must be created exactly once");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() {
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_ms"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("config_version"), "configuration version column required");
    }

    @Test
    void abRunLinksBothArmsUnderOneCorrelationId() {
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "one row per arm per correlation id required");
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() {
        assertTrue(sql.contains("task_identity"), "task identity column required");
        assertTrue(sql.contains("unique (task_identity, attempt_no)"),
                "attempt numbering must be unique per task identity");
    }

    @Test
    void calibrationViewExcludesIncompleteWindows() {
        assertTrue(sql.contains("create view calibration_complete_window"),
                "calibration view required");
        assertTrue(sql.contains("having count(*) filter (where finished_at is null) = 0"),
                "view must exclude windows with open records");
    }

    @Test
    void migrationContainsNoLazyStopMarkers() {
        assertFalse(sql.contains("todo"), "no TODO markers allowed");
        assertFalse(sql.contains("... existing code"), "no lazy stop markers allowed");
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
