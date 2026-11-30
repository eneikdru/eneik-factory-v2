package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__evidence_pool_dispatch_and_ab_outcome.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "Migration resource must exist on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDefinesDispatchEvidenceColumns() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE pool_dispatch_evidence"),
                "pool_dispatch_evidence table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_ms"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("configuration_version"), "configuration version column required");
        assertTrue(sql.contains("task_identity"), "task identity column required for requeue linkage");
    }

    @Test
    void migrationDefinesAbOutcomeCorrelation() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE ab_run_outcome"),
                "ab_run_outcome table must be defined");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("UNIQUE (correlation_id, arm)"),
                "both A/B arms must be uniquely keyed under one correlation id");
    }

    @Test
    void migrationEnforcesConfigurationWindowIndex() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("ix_pool_dispatch_config_window"),
                "configuration window index required for calibration queries");
        assertTrue(sql.contains("ix_ab_run_config_window"),
                "configuration window index required for A/B calibration queries");
    }
}
