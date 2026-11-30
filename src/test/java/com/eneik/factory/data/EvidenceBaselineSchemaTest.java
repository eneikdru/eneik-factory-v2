package com.eneik.factory.data;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused schema-level verification for the evidence baseline migration.
 * Asserts the four acceptance-criteria invariants are expressed in DDL:
 * dispatch record completeness, A/B correlation with identical task input,
 * requeue linkage to one task identity, and complete-window calibration reads.
 */
class EvidenceBaselineSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223435304__create_evidence_baseline_tables.sql");

    private String ddl() throws IOException {
        assertTrue(Files.exists(MIGRATION), "evidence baseline migration must exist");
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("create table if not exists evidence_dispatch_attempt"));
        assertTrue(sql.contains("worker_id"));
        assertTrue(sql.contains("duration_millis"));
        assertTrue(sql.contains("outcome"));
        assertTrue(sql.contains("config_version"));
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("create table if not exists evidence_ab_arm_outcome"));
        assertTrue(sql.contains("correlation_id"));
        assertTrue(sql.contains("task_input_ref"));
        assertTrue(sql.contains("unique (correlation_id, arm)"));
        assertTrue(sql.contains("check (arm in ('a', 'b'))"));
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("create table if not exists evidence_task_identity"));
        assertTrue(sql.contains("foreign key (task_id) references evidence_task_identity (task_id)"));
        assertTrue(sql.contains("unique (task_id, attempt_number)"));
    }

    @Test
    void calibrationReadsOnlyCompleteConfigurationWindows() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("create view if not exists evidence_complete_window_dispatch"));
        assertTrue(sql.contains("window_closed_at is not null"));
        assertTrue(sql.contains("d.recorded_at >= c.window_started_at"));
        assertTrue(sql.contains("d.recorded_at <= c.window_closed_at"));
    }
}
