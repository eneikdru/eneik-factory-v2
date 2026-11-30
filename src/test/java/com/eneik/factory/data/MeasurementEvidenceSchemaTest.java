package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement-evidence migration.
 *
 * <p>Verifies the migration file exists under the reserved version, is additive
 * (no destructive statements), and declares the columns required by the
 * acceptance criteria: worker id, duration, outcome, configuration version,
 * correlation id, task input reference, and requeue linkage.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must exist: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationIsAdditiveOnly() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("create table if not exists pool_dispatch_attempt"),
                "pool_dispatch_attempt table must be created");
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be created");
        assertTrue(sql.contains("create table if not exists config_window"),
                "config_window table must be created");
        assertTrue(!sql.contains("drop table"), "migration must not drop tables");
        assertTrue(!sql.contains("truncate"), "migration must not truncate tables");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_millis"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("config_version"), "configuration version column required");
        assertTrue(sql.contains("task_identity"), "task identity column required");
        assertTrue(sql.contains("requeued_from_id"), "requeue linkage column required");
    }

    @Test
    void abOutcomesShareCorrelationIdAndInputReference() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("uq_ab_arm_outcome_correlation_arm"),
                "A/B arms must be unique per correlation id");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("check (arm in ('a', 'b'))"),
                "arm must be constrained to A or B");
    }

    @Test
    void configWindowSupportsCompleteWindowQueries() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("opened_at"), "config window must record opened_at");
        assertTrue(sql.contains("closed_at"), "config window must record closed_at");
        assertTrue(sql.contains("ix_pool_dispatch_attempt_config_window"),
                "config window index required for calibration queries");
        assertEquals(1, countOccurrences(sql, "create table if not exists"),
                "exactly three tables expected in this migration");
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
