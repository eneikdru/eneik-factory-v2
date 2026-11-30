package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "Migration resource must exist on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDefinesDispatchAttemptEvidenceColumns() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_dispatch_attempt"),
                "evidence_dispatch_attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_ms"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("config_version"), "configuration version column required");
        assertTrue(sql.contains("task_identity"), "task identity column required for requeue linkage");
    }

    @Test
    void migrationLinksRequeuedAttemptsToOneTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("UNIQUE (task_identity, attempt_no)"),
                "attempts of one task identity must be uniquely ordered so requeues stay linked");
        assertTrue(sql.contains("CHECK (attempt_no >= 1)"),
                "attempt numbering must start at 1");
    }

    @Test
    void migrationDefinesAbOutcomeCorrelation() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_ab_run"),
                "evidence_ab_run table must be defined");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_ab_arm_outcome"),
                "evidence_ab_arm_outcome table must be defined");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("UNIQUE (correlation_id, arm)")
                        || sql.contains("PRIMARY KEY (correlation_id, arm)"),
                "both A/B arms must be uniquely keyed under one correlation id");
    }

    @Test
    void migrationRestrictsCalibrationToCompleteWindows() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS evidence_configuration_window"),
                "configuration window table must be defined");
        assertTrue(sql.contains("closed_at"),
                "a window must record when it closed so calibration can exclude open windows");
        assertTrue(sql.contains("ix_evidence_dispatch_attempt_config_window"),
                "configuration window index required for calibration queries");
        assertTrue(sql.contains("ix_evidence_ab_run_config_window"),
                "configuration window index required for A/B calibration queries");
    }

    @Test
    void migrationIsAdditiveOnly() throws IOException {
        String sql = readMigration().toUpperCase(java.util.Locale.ROOT);
        assertTrue(!sql.contains("DROP TABLE"), "migration must not drop tables");
        assertTrue(!sql.contains("DROP COLUMN"), "migration must not drop columns");
        assertTrue(!sql.contains("TRUNCATE"), "migration must not truncate data");
    }
}
