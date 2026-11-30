package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the measurement evidence migration.
 *
 * <p>Asserts the invariants the JTBD depends on: dispatch attempts carry worker
 * id, duration, outcome and the configuration version in force; A/B arm
 * outcomes are keyed by correlation id with an identical task input reference;
 * requeued attempts share one task identity; and calibration can restrict to
 * complete configuration windows.
 */
class MeasurementEvidenceSchemaTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private static String sql;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in = MeasurementEvidenceSchemaTest.class
                .getClassLoader()
                .getResourceAsStream(MIGRATION_PATH)) {
            assertTrue(in != null, "migration resource must exist: " + MIGRATION_PATH);
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void createsTheThreeEvidenceTables() {
        assertTrue(sql.contains("CREATE TABLE configuration_window"));
        assertTrue(sql.contains("CREATE TABLE dispatch_attempt"));
        assertTrue(sql.contains("CREATE TABLE ab_arm_outcome"));
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() {
        List<String> requiredColumns = List.of(
                "worker_id",
                "duration_ms",
                "outcome",
                "configuration_version");
        for (String column : requiredColumns) {
            assertTrue(sql.contains(column), "dispatch_attempt must store " + column);
        }
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() {
        assertTrue(sql.contains("task_id"));
        assertTrue(sql.contains("attempt_ordinal"));
        assertTrue(
                sql.contains("UNIQUE (task_id, attempt_ordinal)"),
                "attempts of one task must be uniquely ordered under a single task identity");
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() {
        assertTrue(sql.contains("correlation_id"));
        assertTrue(sql.contains("task_input_ref"));
        assertTrue(
                sql.contains("UNIQUE (correlation_id, arm)"),
                "both arms must be stored under the same correlation id");
        assertTrue(
                sql.contains("CHECK (arm IN ('A', 'B'))"),
                "only the two A/B arms are admissible");
    }

    @Test
    void calibrationCanRestrictToCompleteConfigurationWindows() {
        assertTrue(sql.contains("is_complete"));
        assertTrue(sql.contains("closed_at"));
        assertTrue(
                sql.contains("CHECK (NOT is_complete OR closed_at IS NOT NULL)"),
                "a complete window must have a closing timestamp");
    }

    @Test
    void migrationUsesTheMandatedVersion() {
        assertEquals(
                "V20261129223435304__create_measurement_evidence_tables.sql",
                MIGRATION_PATH.substring(MIGRATION_PATH.lastIndexOf('/') + 1));
    }
}
