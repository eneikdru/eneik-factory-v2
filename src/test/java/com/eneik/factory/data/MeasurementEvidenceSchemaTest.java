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
 * Focused verification of the measurement evidence migration.
 *
 * <p>Asserts the DDL invariants the acceptance criteria depend on: a dispatch attempt stores worker id,
 * duration, outcome and the configuration version in force; Shadow A/B arms share a correlation id and a
 * single task-input reference; requeued attempts link to one task identity; calibration reads only complete
 * configuration windows.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION_PATH =
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private String migrationSql() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(
                "db/migration/V20261129223435304__create_measurement_evidence_schema.sql")) {
            assertNotNull(in, "migration resource must be on the test classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void migrationFileExistsAtReservedVersion() {
        assertTrue(java.nio.file.Files.exists(java.nio.file.Path.of(MIGRATION_PATH)),
                "migration must exist at the orchestrator-reserved version");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table measurement_dispatch_attempt"), "attempt table must exist");
        assertTrue(sql.contains("worker_id"), "attempt must store worker id");
        assertTrue(sql.contains("duration_millis"), "attempt must store duration");
        assertTrue(sql.contains("outcome"), "attempt must store outcome");
        assertTrue(sql.contains("configuration_window_id"), "attempt must reference the configuration in force");
        assertTrue(sql.contains("create table measurement_configuration_window"),
                "configuration window table must exist");
        assertTrue(sql.contains("configuration_version"), "configuration version must be stored");
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndTaskInputReference() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table measurement_ab_arm_outcome"),
                "a dedicated relation must store per-arm A/B outcomes");
        assertTrue(sql.contains("correlation_id"), "arm outcome must store the correlation id");
        assertTrue(sql.contains("ab_arm"), "arm outcome must store which arm it is");
        assertTrue(sql.contains("task_input_ref"), "task identity must store the task input reference");
        assertTrue(sql.contains("unique (correlation_id, ab_arm)"),
                "each arm may appear at most once per correlation id");
        assertTrue(sql.contains("references measurement_dispatch_attempt"),
                "an arm outcome must reference the attempt that produced it");
        assertTrue(sql.contains("ix_measurement_ab_arm_outcome_correlation"),
                "correlation id must be indexed for arm pairing");
    }

    @Test
    void abArmOutcomeIsTerminalOnly() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("check (outcome in ('succeeded', 'failed', 'cancelled'))"),
                "an A/B arm outcome must be terminal, never pending or requeued");
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table measurement_task_identity"), "task identity table must exist");
        assertTrue(sql.contains("references measurement_task_identity"),
                "attempts must reference the shared task identity");
        assertTrue(sql.contains("unique (task_identity_id, attempt_number)"),
                "attempt numbering must be unique per task identity");
    }

    @Test
    void calibrationReadsOnlyCompleteConfigurationWindows() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("closed_at"), "configuration window must record closure");
        assertTrue(sql.contains("check (closed_at is null or closed_at >= opened_at)"),
                "window closure must not precede opening");
    }

    @Test
    void outcomeTransitionIsGuardedByStatusColumn() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("default 'pending'"), "attempts start in a non-terminal state");
        assertTrue(sql.contains("check (outcome in ('pending', 'succeeded', 'failed', 'cancelled'))"),
                "outcome must be constrained to a closed set");
    }
}
