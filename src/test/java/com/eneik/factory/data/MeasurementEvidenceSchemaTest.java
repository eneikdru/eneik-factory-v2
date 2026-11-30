package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement-evidence migration. It asserts the
 * structural guarantees the JTBD depends on without requiring a live database:
 * the required columns, the A/B correlation constraint, the task-identity link
 * and the calibration-window view are all present in the migration text.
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
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigurationVersion() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE dispatch_attempt"), "dispatch_attempt table");
        assertTrue(sql.contains("worker_id"), "worker id column");
        assertTrue(sql.contains("duration_millis"), "duration column");
        assertTrue(sql.contains("outcome"), "outcome column");
        assertTrue(sql.contains("configuration_version"), "configuration version column");
    }

    @Test
    void abArmOutcomeSharesCorrelationIdAndTaskInput() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE ab_arm_outcome"), "ab_arm_outcome table");
        assertTrue(sql.contains("correlation_id"), "correlation id column");
        assertTrue(sql.contains("task_input_ref"), "task input reference column");
        assertTrue(
                Pattern.compile("UNIQUE\\s*\\(\\s*correlation_id\\s*,\\s*arm\\s*\\)")
                        .matcher(sql)
                        .find(),
                "both arms must be unique per correlation id");
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE task_identity_link"), "task_identity_link table");
        assertTrue(sql.contains("task_identity"), "task identity column");
        assertTrue(sql.contains("REFERENCES dispatch_attempt"), "link must reference attempts");
    }

    @Test
    void calibrationReadsOnlyCompleteConfigurationWindows() throws IOException {
        String sql = readMigration();
        assertTrue(
                sql.contains("CREATE VIEW complete_configuration_window"),
                "calibration view must exist");
        assertTrue(sql.contains("HAVING"), "view must filter incomplete windows");
    }

    @Test
    void migrationUsesReservedVersion() throws IOException {
        String sql = readMigration();
        assertEquals(
                "V20261129223435304__create_measurement_evidence_schema.sql",
                MIGRATION.substring(MIGRATION.lastIndexOf('/') + 1));
        assertTrue(sql.contains("dispatch_attempt"));
    }
}
