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
 * <p>Each test pins one acceptance criterion to a concrete storage guarantee:
 * dispatch evidence carries worker/duration/outcome/config version, A/B arms
 * share one correlation id and one task input reference, requeued attempts link
 * to a single task identity, and calibration can restrict itself to complete
 * configuration windows.</p>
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
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt"),
                "evidence_dispatch_attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_millis"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("config_version"), "configuration version column required");
        assertTrue(sql.contains("ck_evidence_dispatch_attempt_outcome"),
                "outcome must be constrained to the terminal/requeue domain");
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_task_identity"),
                "evidence_task_identity table must be defined");
        assertTrue(sql.contains("UNIQUE (task_identity, attempt_no)"),
                "attempts must be uniquely ordered under one task identity");
        assertTrue(sql.contains("fk_evidence_dispatch_attempt_task"),
                "attempts must reference the task identity");
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputRef() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_ab_run"),
                "evidence_ab_run table must be defined");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome"),
                "evidence_ab_arm_outcome table must be defined");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("PRIMARY KEY (correlation_id, arm)"),
                "both arms must be uniquely keyed under one correlation id");
        assertTrue(sql.contains("CHECK (arm IN ('CONTROL', 'TREATMENT'))"),
                "arm domain must be constrained");
        assertTrue(sql.contains("CHECK (outcome IN ('SUCCEEDED', 'FAILED'))"),
                "A/B arm outcomes must be terminal");
    }

    @Test
    void calibrationCanRestrictToCompleteConfigurationWindows() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_configuration_window"),
                "evidence_configuration_window table must be defined");
        assertTrue(sql.contains("closed_at"),
                "window completeness must be representable via closed_at");
        assertTrue(sql.contains("ix_evidence_dispatch_attempt_config"),
                "configuration index required for calibration queries");
        assertTrue(sql.contains("ix_evidence_ab_run_config"),
                "configuration index required for A/B calibration queries");
    }
}
