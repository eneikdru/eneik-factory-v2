package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused schema checks for the evidence baseline migration.
 *
 * <p>These assertions are deliberately textual: they pin the acceptance
 * criteria (worker id, duration, outcome, configuration version, shared
 * correlation id, task identity linkage, complete-window calibration) to the
 * migration that actually ships, without requiring a live database in the
 * unit-test phase.</p>
 */
class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "Migration resource must exist on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String normalized(String sql) {
        return sql.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    @Test
    void migrationDefinesDispatchEvidenceColumns() throws IOException {
        String sql = normalized(readMigration());
        assertTrue(sql.contains("create table if not exists evidence_dispatch_attempt"),
                "evidence_dispatch_attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_millis"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("config_version"), "configuration version column required");
        assertTrue(sql.contains("task_identity"), "task identity column required for requeue linkage");
    }

    @Test
    void migrationLinksRequeuedAttemptsToOneTaskIdentity() throws IOException {
        String sql = normalized(readMigration());
        assertTrue(sql.contains("create table if not exists evidence_task_identity"),
                "task identity table must be defined");
        assertTrue(sql.contains("foreign key (task_identity) references evidence_task_identity"),
                "attempts must reference the shared task identity");
        assertTrue(sql.contains("unique (task_identity, attempt_no)"),
                "attempt ordinals must be unique per task identity");
    }

    @Test
    void migrationDefinesAbOutcomeCorrelation() throws IOException {
        String sql = normalized(readMigration());
        assertTrue(sql.contains("create table if not exists evidence_ab_run"),
                "evidence_ab_run table must be defined");
        assertTrue(sql.contains("create table if not exists evidence_ab_arm_outcome"),
                "evidence_ab_arm_outcome table must be defined");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("primary key (correlation_id, arm)"),
                "both A/B arms must be uniquely keyed under one correlation id");
    }

    @Test
    void migrationEnforcesConfigurationWindowIndex() throws IOException {
        String sql = normalized(readMigration());
        assertTrue(sql.contains("ix_evidence_dispatch_attempt_config"),
                "configuration window index required for calibration queries");
        assertTrue(sql.contains("ix_evidence_ab_run_config"),
                "configuration window index required for A/B calibration queries");
        assertTrue(sql.contains("closed_at is null or closed_at >= opened_at"),
                "configuration window ordering must be constrained");
    }

    @Test
    void migrationIsAdditiveOnly() throws IOException {
        String sql = normalized(readMigration());
        assertFalse(sql.contains("drop table"), "evidence migration must not drop tables");
        assertFalse(sql.contains("drop column"), "evidence migration must not drop columns");
        assertFalse(sql.contains("truncate"), "evidence migration must not truncate data");
    }
}
