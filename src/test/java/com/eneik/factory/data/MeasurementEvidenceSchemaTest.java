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
 * Focused schema verification for the measurement evidence baseline.
 *
 * <p>Asserts the migration file exists under the orchestrator-reserved version and
 * that it declares the columns required by the acceptance criteria: worker id,
 * duration, outcome and configuration version for dispatch attempts; a shared
 * correlation id plus identical task input reference for Shadow A/B arms; and a
 * task identity that links requeued attempts.</p>
 */
class MeasurementEvidenceSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_schema.sql");

    private static String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void migrationDeclaresDispatchAttemptEvidenceColumns() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists pool_dispatch_attempt"),
                "pool_dispatch_attempt table must be declared");
        for (String column : List.of("worker_id", "duration_millis", "outcome", "config_version")) {
            assertTrue(sql.contains(column), "dispatch attempt must store " + column);
        }
    }

    @Test
    void migrationDeclaresAbOutcomeEvidenceColumns() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be declared");
        for (String column : List.of("correlation_id", "task_input_ref", "arm", "outcome")) {
            assertTrue(sql.contains(column), "ab arm outcome must store " + column);
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("task_identity"), "attempts must be linked by task_identity");
        assertTrue(sql.contains("unique (task_identity, attempt_number)"),
                "attempt numbers must be unique per task identity");
    }

    @Test
    void calibrationQueriesCanRestrictToCompleteConfigWindow() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("config_window_id"),
                "records must carry a configuration window id for calibration filtering");
        assertTrue(sql.contains("idx_pool_dispatch_attempt_config_window"),
                "dispatch attempts must be indexed by configuration window");
        assertTrue(sql.contains("idx_ab_arm_outcome_config_window"),
                "ab outcomes must be indexed by configuration window");
    }

    @Test
    void migrationFileIsReadableAndNonEmpty() throws IOException {
        String sql = migrationSql();
        assertNotNull(sql);
        assertTrue(sql.length() > 0, "migration must not be empty");
    }
}
