package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Focused schema assertions for the measurement evidence migration.
 *
 * <p>Deterministic by construction: the test reads a classpath resource and
 * asserts on its text. No clock, no randomness, no database connection.</p>
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "Migration resource must exist on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_dispatch_attempt"),
                "measurement_dispatch_attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_millis"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("configuration_window_id"),
                "configuration version in force must be referenced");
        assertTrue(sql.contains("task_identity_id"),
                "task identity reference required for requeue linkage");
    }

    @Test
    void requeuedAttemptsAreLinkedToOneTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_task_identity"),
                "measurement_task_identity table must be defined");
        assertTrue(sql.contains("UNIQUE (task_identity)"),
                "task identity must be unique so requeues share one identity");
        assertTrue(sql.contains("UNIQUE (task_identity_id, attempt_number)"),
                "attempts must be uniquely ordered within one task identity");
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_ab_run"),
                "measurement_ab_run table must be defined");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("UNIQUE (correlation_id)"),
                "one A/B run per correlation id");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_ab_arm_outcome"),
                "measurement_ab_arm_outcome table must be defined");
        assertTrue(sql.contains("UNIQUE (ab_run_id, arm)"),
                "both A/B arms must be uniquely keyed under one run");
    }

    @Test
    void calibrationCanRestrictToCompleteConfigurationWindows() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS measurement_configuration_window"),
                "measurement_configuration_window table must be defined");
        assertTrue(sql.contains("closed_at"),
                "window completeness must be observable via closed_at");
        assertTrue(sql.contains("ix_measurement_dispatch_attempt_window"),
                "configuration window index required for calibration queries");
        assertTrue(sql.contains("ix_measurement_ab_run_window"),
                "configuration window index required for A/B calibration queries");
    }

    @Test
    void migrationIsAdditiveOnly() throws IOException {
        String sql = readMigration().toUpperCase(java.util.Locale.ROOT);
        assertTrue(!sql.contains("DROP TABLE"), "migration must not drop tables");
        assertTrue(!sql.contains("TRUNCATE"), "migration must not truncate tables");
        assertTrue(!sql.contains("DELETE FROM"), "migration must not delete rows");
    }
}
