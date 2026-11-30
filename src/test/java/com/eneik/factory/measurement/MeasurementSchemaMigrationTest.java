package com.eneik.factory.measurement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused contract test for the measurement evidence migration.
 *
 * <p>Asserts the DDL contract that the acceptance criteria depend on: dispatch
 * attempts carry worker id, duration, outcome and configuration version; A/B arms
 * share a correlation id and an identical task input reference; requeued attempts
 * are linked by one task identity; and calibration only sees closed windows.
 */
class MeasurementSchemaMigrationTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private static String ddl;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in = MeasurementSchemaMigrationTest.class
                .getClassLoader().getResourceAsStream(MIGRATION_PATH)) {
            assertTrue(in != null, "migration resource must exist on the classpath: " + MIGRATION_PATH);
            ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String normalized() {
        return ddl.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    @Test
    void createsDispatchAttemptTableWithRequiredEvidenceColumns() {
        String sql = normalized();
        assertTrue(sql.contains("create table dispatch_attempt"),
                "dispatch_attempt table must be created");
        for (String column : List.of(
                "task_identity",
                "attempt_ordinal",
                "worker_id",
                "outcome",
                "duration_millis",
                "config_version")) {
            assertTrue(sql.contains(column),
                    "dispatch_attempt must store column: " + column);
        }
    }

    @Test
    void createsAbRunTableSharingCorrelationIdAndTaskInputReference() {
        String sql = normalized();
        assertTrue(sql.contains("create table ab_run"), "ab_run table must be created");
        assertTrue(sql.contains("correlation_id"), "ab_run must store correlation_id");
        assertTrue(sql.contains("task_input_ref"), "ab_run must store task_input_ref");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "each arm must appear at most once per correlation id");
    }

    @Test
    void requeuedAttemptsAreLinkedToOneTaskIdentity() {
        String sql = normalized();
        assertTrue(sql.contains("unique (task_identity, attempt_ordinal)"),
                "attempts of one task identity must be uniquely ordered, linking requeues");
        assertTrue(sql.contains("'requeued'"),
                "requeue outcome must be representable");
    }

    @Test
    void calibrationViewOnlyExposesClosedConfigurationWindows() {
        String sql = normalized();
        assertTrue(sql.contains("create view calibration_evidence"),
                "calibration_evidence view must be created");
        assertFalse(sql.contains("where da.config_window_closed = false"),
                "calibration view must not select open windows");
        assertEquals(2, countOccurrences(sql, "config_window_closed = true"),
                "both evidence sources must be filtered to closed windows");
    }

    @Test
    void migrationDoesNotRecreateExistingTables() {
        String sql = normalized();
        assertEquals(2, countOccurrences(sql, "create table "),
                "migration must create exactly the two new evidence tables");
        assertFalse(sql.contains("drop table"),
                "migration must not drop existing tables");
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
