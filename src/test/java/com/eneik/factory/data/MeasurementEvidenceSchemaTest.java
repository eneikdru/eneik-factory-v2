package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the measurement evidence migration: the schema must
 * store worker id, duration, outcome and configuration version for every
 * dispatch attempt, and both A/B arms under one correlation id with an
 * identical task input reference.
 */
class MeasurementEvidenceSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_schema.sql");

    private String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists dispatch_attempt"),
                "dispatch_attempt table must be created");
        for (String column : List.of("worker_id", "duration_millis", "outcome", "configuration_version")) {
            assertTrue(sql.contains(column), "dispatch_attempt must define column " + column);
        }
    }

    @Test
    void dispatchAttemptLinksRequeuedAttemptsToOneTaskIdentity() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("task_identity"), "dispatch_attempt must carry task_identity");
        assertTrue(sql.contains("attempt_number"), "dispatch_attempt must carry attempt_number");
        assertTrue(sql.contains("unique (task_identity, attempt_number)"),
                "attempts must be uniquely identified per task identity");
    }

    @Test
    void abArmOutcomeStoresBothArmsUnderOneCorrelationId() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be created");
        assertTrue(sql.contains("correlation_id"), "ab_arm_outcome must carry correlation_id");
        assertTrue(sql.contains("task_input_reference"),
                "ab_arm_outcome must carry task_input_reference");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "both arms must be uniquely keyed under one correlation id");
    }

    @Test
    void calibrationViewExposesOnlyCompleteConfigurationWindows() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create or replace view complete_configuration_window"),
                "calibration view must exist");
        assertTrue(sql.contains("having count(*) filter (where outcome not in ('completed', 'failed')) = 0"),
                "calibration view must exclude windows with non-terminal attempts");
    }

    @Test
    void migrationUsesReservedFlywayVersion() {
        assertNotNull(MIGRATION.getFileName());
        assertTrue(MIGRATION.getFileName().toString().startsWith("V20261129223435304__"),
                "migration must use the orchestrator-reserved Flyway version");
    }
}
