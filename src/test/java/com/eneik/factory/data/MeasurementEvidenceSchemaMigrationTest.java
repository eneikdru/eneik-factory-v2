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
 * Verifies the measurement-evidence Flyway migration declares the storage
 * contract required by the pool-dispatch / A/B evidence JTBD.
 */
class MeasurementEvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must exist on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresAllEvidenceTables() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("create table if not exists configuration_window"),
                "configuration_window table must be declared");
        assertTrue(sql.contains("create table if not exists task_identity"),
                "task_identity table must be declared");
        assertTrue(sql.contains("create table if not exists pool_dispatch_evidence"),
                "pool_dispatch_evidence table must be declared");
        assertTrue(sql.contains("create table if not exists ab_run_evidence"),
                "ab_run_evidence table must be declared");
        assertTrue(sql.contains("create table if not exists task_attempt_link"),
                "task_attempt_link table must be declared");
    }

    @Test
    void poolDispatchStoresWorkerDurationOutcomeAndConfiguration() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("worker_id"), "worker id must be stored");
        assertTrue(sql.contains("duration_millis"), "duration must be stored");
        assertTrue(sql.contains("outcome"), "outcome must be stored");
        assertTrue(sql.contains("configuration_version"),
                "configuration version in force must be stored");
    }

    @Test
    void abRunSharesCorrelationIdAndTaskInputReference() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("correlation_id"), "correlation id must be stored");
        assertTrue(sql.contains("task_input_ref"), "task input reference must be stored");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "both arms must be unique per correlation id");
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("unique (task_id, attempt_number)"),
                "attempt numbers must be unique per task identity");
        assertTrue(sql.contains("create table if not exists task_attempt_link"),
                "attempt link table must exist to join attempts to one task identity");
    }

    @Test
    void calibrationWindowRequiresClosedInterval() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("closed_at"),
                "configuration window must expose a closed_at boundary for calibration queries");
        assertTrue(sql.contains("closed_at is null or closed_at >= opened_at"),
                "configuration window must enforce a well-ordered interval");
    }

    @Test
    void migrationIsAdditiveAndIdempotent() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertEquals(0, countOccurrences(sql, "create table "),
                "every CREATE TABLE must be guarded with IF NOT EXISTS");
        assertTrue(countOccurrences(sql, "create table if not exists") >= 5,
                "all five evidence tables must be created idempotently");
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
