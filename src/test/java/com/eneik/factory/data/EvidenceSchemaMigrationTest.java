package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Focused schema checks for the measurement-evidence baseline migration.
 *
 * <p>Reads the migration straight off the classpath, so the test needs no live
 * database and is fully deterministic. Each test maps to one acceptance
 * criterion of the evidence-baseline slice.</p>
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "Migration resource must exist on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_dispatch_attempt"),
                "measurement_dispatch_attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_ms"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("config_version"), "configuration version column required");
        assertTrue(sql.contains("CHECK (duration_ms >= 0)"),
                "duration must be non-negative");
        assertTrue(sql.contains("CHECK (outcome IN ('COMPLETED', 'FAILED', 'REQUEUED'))"),
                "outcome domain must be closed");
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_task_identity"),
                "task identity table must be defined");
        assertTrue(sql.contains("task_identity"), "task identity column required");
        assertTrue(sql.contains("UNIQUE (task_identity, attempt_no)"),
                "attempts of one task must be uniquely ordered under one task identity");
        assertTrue(sql.contains("FOREIGN KEY (task_identity) REFERENCES measurement_task_identity"),
                "attempts must be linked to the task identity");
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputRef() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_ab_run"),
                "measurement_ab_run table must be defined");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_ab_arm_outcome"),
                "measurement_ab_arm_outcome table must be defined");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("UNIQUE (correlation_id, arm)"),
                "both A/B arms must be uniquely keyed under one correlation id");
        assertTrue(sql.contains("CHECK (arm IN ('CONTROL', 'TREATMENT'))"),
                "arm domain must be closed");
    }

    @Test
    void calibrationReadsOnlyCompleteConfigurationWindows() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_configuration_window"),
                "configuration window table must be defined");
        assertTrue(sql.contains("closed_at"),
                "window completeness must be expressed by closed_at");
        assertTrue(sql.contains("ix_measurement_dispatch_attempt_config_window"),
                "configuration window index required for calibration queries");
        assertTrue(sql.contains("ix_measurement_ab_arm_outcome_config_window"),
                "configuration window index required for A/B calibration queries");
    }

    @Test
    void migrationIsAdditiveAndIdempotent() throws IOException {
        String sql = readMigration();
        assertFalse(sql.toUpperCase().contains("DROP TABLE"),
                "evidence migration must be additive-only");
        assertFalse(sql.toUpperCase().contains("DROP COLUMN"),
                "evidence migration must not drop columns");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS"),
                "table creation must be idempotent");
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS"),
                "index creation must be idempotent");
    }
}
