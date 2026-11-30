package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Focused checks for the measurement-storage Flyway migration.
 *
 * <p>Verifies that the migration exists under the reserved version, is the only
 * migration with that version, and declares the columns and constraints the
 * acceptance criteria depend on. This is a static schema check; it does not
 * require a live database.
 */
class MeasurementStorageMigrationTest {

    private static final Path MIGRATION_DIR = Path.of("src/main/resources/db/migration");
    private static final String RESERVED_VERSION = "V20261129223435304";

    private static String readMigration() throws IOException {
        try (Stream<Path> files = Files.list(MIGRATION_DIR)) {
            List<Path> matches = files
                    .filter(p -> p.getFileName().toString().startsWith(RESERVED_VERSION + "__"))
                    .collect(Collectors.toList());
            assertEquals(1, matches.size(),
                    "exactly one migration must use the reserved version " + RESERVED_VERSION);
            return Files.readString(matches.get(0), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationUsesReservedVersionAndIsUnique() throws IOException {
        String sql = readMigration();
        assertFalse(sql.isBlank(), "migration must not be empty");
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfig() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE dispatch_attempt"),
                "dispatch_attempt table must be created");
        assertTrue(sql.contains("worker_id"), "worker id must be stored");
        assertTrue(sql.contains("duration_ms"), "duration must be stored");
        assertTrue(sql.contains("outcome"), "outcome must be stored");
        assertTrue(sql.contains("config_version"), "config version must be stored");
        assertTrue(sql.contains("task_identity"), "task identity must be stored");
    }

    @Test
    void abOutcomeSharesCorrelationIdAndInputRef() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE ab_arm_outcome"),
                "ab_arm_outcome table must be created");
        assertTrue(sql.contains("correlation_id"), "correlation id must be stored");
        assertTrue(sql.contains("task_input_ref"), "task input reference must be stored");
        assertTrue(sql.contains("UNIQUE (correlation_id, arm)"),
                "each arm must be unique per correlation id");
    }

    @Test
    void configurationWindowExposesCompletenessForCalibration() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE configuration_window"),
                "configuration_window table must be created");
        assertTrue(sql.contains("complete"),
                "completeness marker is required to filter calibration queries");
    }
}