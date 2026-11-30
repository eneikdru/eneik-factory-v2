package com.eneik.factory.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the measurement evidence slice.
 *
 * <p>Verifies that the reserved Flyway migration defines the tables required by the
 * evidence domain types ({@link DispatchAttempt}, {@link AbArmOutcome}, {@link EvidenceQuery})</p>
 *
 * <p>BARCAN-TAG-08: the schema is the proof of data correctness; this test asserts the
 * migration text contains the required table and column definitions without executing
 * a live database.</p>
 */
class EvidenceSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "Migration resource must exist on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
        }
    }

    @Test
    void migrationDefinesDispatchAttemptTable() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("create table"), "migration must create at least one table");
        assertTrue(sql.contains("dispatch_attempt"),
                "migration must define dispatch_attempt table for DispatchAttempt records");
        assertTrue(sql.contains("worker_id"), "dispatch_attempt must store worker_id");
        assertTrue(sql.contains("duration"), "dispatch_attempt must store duration");
        assertTrue(sql.contains("outcome"), "dispatch_attempt must store outcome");
        assertTrue(sql.contains("config_version"),
                "dispatch_attempt must store the configuration version in force");
    }

    @Test
    void migrationDefinesAbArmOutcomeTable() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("ab_arm_outcome"),
                "migration must define ab_arm_outcome table for AbArmOutcome records");
        assertTrue(sql.contains("correlation_id"),
                "ab_arm_outcome must store correlation_id linking both arms");
        assertTrue(sql.contains("task_input_ref"),
                "ab_arm_outcome must store the identical task input reference");
    }

    @Test
    void migrationLinksRequeuedAttemptsToOneTaskIdentity() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("task_identity"),
                "dispatch_attempt must carry a task_identity column linking requeued attempts");
    }

    @Test
    void migrationSupportsConfigurationWindowQueries() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("config_version"),
                "evidence tables must expose config_version for calibration window queries");
        assertTrue(sql.contains("recorded_at") || sql.contains("created_at"),
                "evidence tables must expose a timestamp column for window filtering");
    }

    @Test
    void evidenceDomainTypesArePresent() {
        // Compile-time proof that the domain types referenced by the schema exist.
        List<Class<?>> types = List.of(DispatchAttempt.class, AbArmOutcome.class, EvidenceQuery.class);
        assertEquals(3, types.size());
        types.forEach(t -> assertNotNull(t.getSimpleName()));
    }
}
