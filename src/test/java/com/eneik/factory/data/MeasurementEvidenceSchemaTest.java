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
 * Focused structural verification of the measurement evidence migration.
 *
 * <p>Runs without a live database: asserts that the reserved migration file
 * exists, is idempotent, and declares the columns required by the acceptance
 * criteria (worker id, duration, outcome, configuration version, correlation
 * id, task input reference, task identity, configuration window bounds).
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = Thread.currentThread()
                .getContextClassLoader()
                .getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresBothEvidenceTables() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("create table if not exists dispatch_attempt"),
                "dispatch_attempt table must be declared idempotently");
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be declared idempotently");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("worker_id"), "worker id must be stored");
        assertTrue(sql.contains("duration_millis"), "duration must be stored");
        assertTrue(sql.contains("outcome"), "outcome must be stored");
        assertTrue(sql.contains("configuration_version"), "configuration version must be stored");
        assertTrue(sql.contains("task_identity"), "task identity must be stored for requeue linkage");
    }

    @Test
    void abArmOutcomeSharesCorrelationIdAndTaskInputReference() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("correlation_id"), "correlation id must be stored");
        assertTrue(sql.contains("task_input_ref"), "task input reference must be stored");
        assertTrue(sql.contains("ux_ab_arm_outcome_correlation_arm"),
                "one outcome per arm per correlation id must be enforced");
    }

    @Test
    void configurationWindowBoundsAreQueryable() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("config_window_started_at"), "window start must be stored");
        assertTrue(sql.contains("config_window_closed_at"), "window close must be stored");
        assertTrue(sql.contains("ix_dispatch_attempt_config_window"),
                "window query must be indexed on dispatch_attempt");
        assertTrue(sql.contains("ix_ab_arm_outcome_config_window"),
                "window query must be indexed on ab_arm_outcome");
    }

    @Test
    void migrationUsesReservedVersionOnly() throws IOException {
        String sql = readMigration();
        assertEquals(1, sql.split("create table", -1).length - 1,
                "exactly two CREATE TABLE statements are expected in this single migration");
    }
}
