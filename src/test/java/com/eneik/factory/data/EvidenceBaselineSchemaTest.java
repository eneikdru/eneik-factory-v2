package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the evidence baseline migration.
 *
 * <p>Asserts the DDL invariants the acceptance criteria depend on: a dispatch attempt stores worker id,
 * duration, outcome and the configuration version in force; Shadow A/B arms share a correlation id and a
 * single task-input reference; requeued attempts link to one task identity; calibration reads only complete
 * configuration windows. Pure resource-content check: no database, no clock, no randomness.</p>
 */
class EvidenceBaselineSchemaTest {

    private static final String RESOURCE =
            "db/migration/V20261129223435304__evidence_baseline_measurement_schema.sql";

    private String migrationSql() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void migrationExistsAtReservedVersion() {
        assertTrue(java.nio.file.Files.exists(java.nio.file.Path.of(
                        "src/main/resources/" + RESOURCE)),
                "migration must exist at the orchestrator-reserved version");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists evidence_dispatch_attempt"),
                "dispatch attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "attempt must store worker id");
        assertTrue(sql.contains("duration_millis"), "attempt must store duration");
        assertTrue(sql.contains("outcome"), "attempt must store outcome");
        assertTrue(sql.contains("config_version"), "attempt must store the configuration version in force");
        assertTrue(sql.contains("references evidence_configuration_window"),
                "attempt must reference the configuration window in force");
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndTaskInputReference() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists evidence_ab_run"), "A/B run table must exist");
        assertTrue(sql.contains("create table if not exists evidence_ab_arm_outcome"),
                "A/B arm outcome table must exist");
        assertTrue(sql.contains("correlation_id"), "A/B run must be keyed by correlation id");
        assertTrue(sql.contains("task_input_ref"), "A/B run must store the task input reference");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "both A/B arms must be uniquely keyed under one correlation id");
        assertTrue(sql.contains("ix_evidence_ab_run_task_input_ref"),
                "task input reference must be indexed for arm pairing");
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists evidence_task_identity"),
                "task identity table must exist");
        assertTrue(sql.contains("references evidence_task_identity"),
                "attempts must reference the shared task identity");
        assertTrue(sql.contains("unique (task_identity, attempt_no)"),
                "attempt numbering must be unique per task identity");
        assertTrue(sql.contains("check (attempt_no >= 1)"),
                "attempt numbering must start at one");
    }

    @Test
    void calibrationReadsOnlyCompleteConfigurationWindows() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists evidence_configuration_window"),
                "configuration window table must exist");
        assertTrue(sql.contains("closed_at"), "configuration window must record closure");
        assertTrue(sql.contains("check (closed_at is null or closed_at >= opened_at)"),
                "window closure must not precede opening");
        assertTrue(sql.contains("ix_evidence_dispatch_attempt_config_window"),
                "configuration window index required for calibration queries");
    }

    @Test
    void outcomeIsConstrainedToAClosedSet() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("check (outcome in ('succeeded', 'failed', 'requeued'))"),
                "dispatch outcome must be constrained to a closed set");
        assertTrue(sql.contains("check (outcome in ('succeeded', 'failed'))"),
                "A/B arm outcome must be terminal");
        assertTrue(sql.contains("check (arm in ('control', 'treatment'))"),
                "A/B arm must be constrained to a closed set");
    }
}
