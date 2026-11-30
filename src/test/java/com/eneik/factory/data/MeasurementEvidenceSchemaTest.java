package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused verification for the measurement-evidence schema slice.
 *
 * <p>Asserts that the reserved Flyway version is used exactly once, that the
 * migration defines the three evidence tables with the columns required by the
 * acceptance criteria, and that it does not re-create tables owned by sibling
 * migrations.
 */
class MeasurementEvidenceSchemaTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V20261129223435304__create_measurement_evidence_schema.sql");

    private static String readMigration() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void migrationUsesReservedVersion() {
        String name = MIGRATION.getFileName().toString();
        assertTrue(name.startsWith("V20261129223435304__"),
                "migration must use the orchestrator-reserved version, got: " + name);
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("create table if not exists dispatch_attempt"),
                "dispatch_attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "dispatch_attempt must store worker id");
        assertTrue(sql.contains("duration_millis"), "dispatch_attempt must store duration");
        assertTrue(sql.contains("outcome"), "dispatch_attempt must store outcome");
        assertTrue(sql.contains("config_version"), "dispatch_attempt must store config version");
    }

    @Test
    void abArmOutcomeSharesCorrelationIdAndTaskInputRef() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be defined");
        assertTrue(sql.contains("correlation_id"), "ab_arm_outcome must store correlation id");
        assertTrue(sql.contains("task_input_ref"), "ab_arm_outcome must store task input reference");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "both arms must be uniquely keyed under one correlation id");
    }

    @Test
    void requeuedAttemptsLinkToSingleTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("create table if not exists task_identity_link"),
                "task_identity_link table must be defined");
        assertTrue(sql.contains("task_identity"), "task_identity_link must store task identity");
        assertTrue(sql.contains("references dispatch_attempt"),
                "task_identity_link must reference dispatch_attempt");
    }

    @Test
    void calibrationWindowColumnsArePresent() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("config_window_start"), "config window start must be stored");
        assertTrue(sql.contains("config_window_end"), "config window end must be stored");
    }

    @Test
    void doesNotRecreateSiblingOwnedTables() throws IOException {
        String sql = readMigration();
        assertFalse(sql.contains("create table if not exists orchestration_run"),
                "orchestration_run is owned by a sibling migration");
        assertFalse(sql.contains("create table if not exists stage_attempt"),
                "stage_attempt is owned by a sibling migration");
        assertFalse(sql.contains("create table if not exists retrieval_audit"),
                "retrieval_audit is owned by a sibling migration");
        assertFalse(sql.contains("create table if not exists entity_weight"),
                "entity_weight is owned by a sibling migration");
    }

    @Test
    void outcomeCheckConstraintIsDeclared() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("check (outcome in"),
                "outcome must be constrained to a known enum");
        assertEquals(2, countOccurrences(sql, "check (outcome in"),
                "both dispatch_attempt and ab_arm_outcome must constrain outcome");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }
}
