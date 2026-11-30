package com.eneik.factory.data;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused structural verification of the measurement-evidence migration.
 * Asserts the schema carries the fields required by the acceptance criteria:
 * worker id, duration, outcome, configuration version, correlation id and
 * task input reference, plus the complete-configuration-window read model.
 */
class MeasurementEvidenceMigrationTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_tables.sql");

    private String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists dispatch_attempt"),
                "dispatch_attempt table must be created");
        assertTrue(sql.contains("worker_id"), "worker id must be stored");
        assertTrue(sql.contains("duration_millis"), "duration must be stored");
        assertTrue(sql.contains("outcome"), "outcome must be stored");
        assertTrue(sql.contains("config_version"), "configuration version must be stored");
    }

    @Test
    void abArmOutcomeLinksBothArmsUnderOneCorrelationId() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be created");
        assertTrue(sql.contains("correlation_id"), "correlation id must be stored");
        assertTrue(sql.contains("task_input_ref"), "task input reference must be stored");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "each arm must be unique per correlation id");
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("task_identity"), "task identity must be stored");
        assertTrue(sql.contains("unique (task_identity, attempt_number)"),
                "attempts must be uniquely numbered per task identity");
    }

    @Test
    void calibrationViewRestrictsToCompleteConfigurationWindows() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create or replace view calibration_evidence"),
                "calibration read model view must be created");
        assertTrue(sql.contains("config_window_open = true"),
                "view must filter to open configuration windows");
        assertTrue(sql.contains("config_window_open = false"),
                "view must exclude versions with a closed window");
    }
}
