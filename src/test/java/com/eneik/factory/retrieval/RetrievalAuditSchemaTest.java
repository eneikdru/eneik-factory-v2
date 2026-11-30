package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Verifies the retrieval audit migration declares the schema required by the
 * acceptance criteria: run records with status/tie-break/failed-slot, per-run
 * selections with effective weights, weight-ordered lookup index, and
 * cascade-delete retention that preserves referential integrity.
 *
 * <p>The test reads the migration SQL from the classpath rather than driving
 * Flyway programmatically, so it does not require the Flyway Java API on the
 * test classpath.
 */
class RetrievalAuditSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223429786__retrieval_audit_schema.sql";

    private String loadMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresRetrievalRunTable() throws IOException {
        String sql = loadMigration().toLowerCase();
        assertTrue(sql.contains("create table retrieval_run"),
                "retrieval_run table must be created");
        assertTrue(sql.contains("run_id"), "run_id column required");
        assertTrue(sql.contains("status"), "status column required");
        assertTrue(sql.contains("tie_break"), "tie_break column required");
        assertTrue(sql.contains("failed_slot_id"), "failed_slot_id column required");
    }

    @Test
    void migrationDeclaresRetrievalSelectionTable() throws IOException {
        String sql = loadMigration().toLowerCase();
        assertTrue(sql.contains("create table retrieval_selection"),
                "retrieval_selection table must be created");
        assertTrue(sql.contains("slot_id"), "slot_id column required");
        assertTrue(sql.contains("effective_weight"), "effective_weight column required");
    }

    @Test
    void selectionsAreForeignKeyedToRunWithCascadeDelete() throws IOException {
        String sql = loadMigration().toLowerCase();
        assertTrue(sql.contains("references retrieval_run"),
                "selections must reference retrieval_run");
        assertTrue(sql.contains("on delete cascade"),
                "retention purge must cascade-delete selections with their run");
    }

    @Test
    void weightOrderedLookupIndexExists() throws IOException {
        String sql = loadMigration().toLowerCase();
        assertTrue(sql.contains("ix_retrieval_selection_run_weight"),
                "weight-ordered lookup index required for per-run weight ordering");
        assertTrue(sql.contains("effective_weight desc"),
                "index must order by effective_weight descending");
    }
}
