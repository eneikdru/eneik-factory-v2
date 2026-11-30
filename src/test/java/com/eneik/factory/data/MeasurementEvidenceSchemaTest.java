package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the measurement evidence migration.
 *
 * <p>Asserts that the mandated migration file exists and declares the tables,
 * columns and constraints the evidence slice depends on. This is a static
 * check: it does not require a live database, so it is deterministic and
 * reproducible in CI.
 */
class MeasurementEvidenceSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src", "main", "resources", "db", "migration",
            "V20261129223435304__create_measurement_evidence_schema.sql");

    private static String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void migrationDeclaresDispatchAttemptTable() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists pool_dispatch_attempt"),
                "pool_dispatch_attempt table must be declared");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_millis"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("configuration_version"), "configuration version column required");
        assertTrue(sql.contains("task_identity"), "task identity column required for requeue linkage");
    }

    @Test
    void migrationDeclaresAbArmOutcomeTable() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be declared");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_reference"), "task input reference column required");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "both arms must be unique per correlation id");
    }

    @Test
    void migrationIsIdempotent() throws IOException {
        String sql = migrationSql();
        long createTableCount = sql.split("create table if not exists", -1).length - 1;
        assertEquals(2, createTableCount, "exactly two idempotent table creations expected");
        assertTrue(sql.contains("create index if not exists"),
                "indexes must be created idempotently");
    }
}
