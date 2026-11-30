package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the evidence baseline migration.
 *
 * <p>Verifies that the migration file exists under the reserved Flyway version and that it
 * declares the columns required by the acceptance criteria: worker id, duration, outcome and
 * configuration version for dispatch attempts; shared correlation id and identical task input
 * reference for A/B arms; and a configuration window for calibration queries.
 */
class EvidenceBaselineSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must exist: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void migrationDeclaresDispatchAttemptEvidenceColumns() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("create table if not exists pool_dispatch_attempt"),
                "dispatch attempt table must be declared");
        assertTrue(sql.contains("worker_id"), "worker id must be stored");
        assertTrue(sql.contains("duration_millis"), "duration must be stored");
        assertTrue(sql.contains("outcome"), "outcome must be stored");
        assertTrue(sql.contains("config_version"), "configuration version must be stored");
        assertTrue(sql.contains("task_identity"), "task identity must be stored for requeue linkage");
    }

    @Test
    void migrationDeclaresAbArmOutcomeLinkage() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "A/B arm outcome table must be declared");
        assertTrue(sql.contains("correlation_id"), "correlation id must be stored");
        assertTrue(sql.contains("task_input_ref"), "task input reference must be stored");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "each correlation id must hold at most one outcome per arm");
    }

    @Test
    void migrationDeclaresConfigurationWindowForCalibration() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("config_window_start"), "window start must be stored");
        assertTrue(sql.contains("config_window_end"), "window end must be stored");
        assertTrue(sql.contains("config_window_end >= config_window_start"),
                "window bounds must be ordered");
    }

    @Test
    void migrationUsesReservedFlywayVersion() {
        assertEquals("V20261129223435304__create_evidence_baseline_tables.sql",
                MIGRATION.substring(MIGRATION.lastIndexOf('/') + 1),
                "migration must use the orchestrator-reserved version");
    }
}
