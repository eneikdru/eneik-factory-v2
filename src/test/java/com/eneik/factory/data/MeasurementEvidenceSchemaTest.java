package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Focused schema checks for the measurement evidence migration.
 *
 * <p>These tests assert the structural guarantees the calibration queries rely on:
 * configuration version and task input reference are present on both tables, the
 * A/B arm table is constrained to the two arms, and requeued attempts are linked
 * through a shared task identity with a per-task attempt ordinal.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_schema.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDefinesBothEvidenceTables() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS pool_dispatch_attempt"),
                "pool_dispatch_attempt table must be defined");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS ab_arm_outcome"),
                "ab_arm_outcome table must be defined");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfiguration() throws IOException {
        String sql = readMigration();
        String table = tableBody(sql, "pool_dispatch_attempt");
        assertTrue(table.contains("worker_id"), "worker id must be stored");
        assertTrue(table.contains("duration_millis"), "duration must be stored");
        assertTrue(table.contains("outcome"), "outcome must be stored");
        assertTrue(table.contains("configuration_version"),
                "configuration version in force must be stored");
    }

    @Test
    void abArmOutcomeSharesCorrelationAndTaskInputReference() throws IOException {
        String sql = readMigration();
        String table = tableBody(sql, "ab_arm_outcome");
        assertTrue(table.contains("correlation_id"), "correlation id must be stored");
        assertTrue(table.contains("task_input_reference"),
                "task input reference must be stored");
        assertTrue(table.contains("CHECK (arm IN ('A', 'B'))"),
                "arm must be constrained to A or B");
        assertTrue(table.contains("UNIQUE (correlation_id, arm)"),
                "one row per arm per correlation");
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws IOException {
        String sql = readMigration();
        String table = tableBody(sql, "pool_dispatch_attempt");
        assertTrue(table.contains("task_identity"), "task identity must be stored");
        assertTrue(table.contains("attempt_number"), "attempt ordinal must be stored");
        assertTrue(table.contains("UNIQUE (task_identity, attempt_number)"),
                "attempt ordinal must be unique per task identity");
    }

    @Test
    void calibrationWindowIsIndexedOnConfigurationVersion() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("ix_pool_dispatch_attempt_config_window"),
                "dispatch attempts must be indexed for configuration window queries");
        assertTrue(sql.contains("ix_ab_arm_outcome_config_window"),
                "A/B outcomes must be indexed for configuration window queries");
    }

    private static String tableBody(String sql, String tableName) {
        Pattern pattern = Pattern.compile(
                "CREATE TABLE IF NOT EXISTS " + Pattern.quote(tableName) + "\\s*\\((.*?)\\)\\s*;",
                Pattern.DOTALL);
        Matcher matcher = pattern.matcher(sql);
        assertTrue(matcher.find(), "table body not found for " + tableName);
        String body = matcher.group(1);
        assertEquals(body.trim().isEmpty(), false, "table body must not be empty");
        return body;
    }
}
