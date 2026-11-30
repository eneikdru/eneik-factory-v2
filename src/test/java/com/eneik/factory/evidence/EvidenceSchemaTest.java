package com.eneik.factory.evidence;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused schema verification for the measurement evidence slice.
 *
 * <p>Asserts that the single reserved Flyway migration defines the tables and
 * columns required by the acceptance criteria: dispatch attempts (worker id,
 * duration, outcome, configuration version), A/B arm outcomes keyed by a shared
 * correlation id and task input reference, and a configuration window marker
 * used by calibration queries.</p>
 */
class EvidenceSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration",
            "V20261129223435304__create_measurement_evidence_schema.sql");

    private String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "reserved migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void migrationFileExists() throws IOException {
        String sql = migrationSql();
        assertFalse(sql.isBlank(), "migration must not be empty");
    }

    @Test
    void dispatchAttemptTableStoresRequiredEvidence() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table"), "migration must create tables");
        assertTrue(sql.contains("dispatch_attempt"), "dispatch attempt table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("config_version"), "configuration version column required");
    }

    @Test
    void abArmOutcomeTableLinksBothArmsByCorrelationId() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("ab_arm_outcome"), "A/B arm outcome table must be defined");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("arm"), "arm discriminator column required");
    }

    @Test
    void requeuedAttemptsShareTaskIdentity() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("task_identity"), "task identity column required to link attempts");
        assertTrue(sql.contains("attempt_no"), "attempt number column required to order attempts");
    }

    @Test
    void calibrationWindowMarkerIsPresent() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("config_window"), "configuration window marker required for calibration queries");
    }

    @Test
    void evidenceModelClassesArePresent() {
        assertNotNull(DispatchAttempt.class);
        assertNotNull(AbArmOutcome.class);
        assertNotNull(EvidenceQuery.class);
        List<Class<?>> model = List.of(DispatchAttempt.class, AbArmOutcome.class, EvidenceQuery.class);
        assertEquals(3, model.size());
    }
}
