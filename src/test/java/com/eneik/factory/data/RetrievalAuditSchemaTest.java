package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the retrieval audit migration.
 *
 * <p>Asserts the migration file exists at the orchestrator-reserved version and
 * declares the tables, degraded-run support, weight-ordered index and
 * retention-safe purge semantics required by the acceptance criteria.</p>
 */
class RetrievalAuditSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_audit_schema.sql");

    private String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist at reserved version");
        return Files.readString(MIGRATION, StandardCharsets.UTF_8);
    }

    @Test
    void migrationDeclaresRunAndSelectionTables() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("CREATE TABLE retrieval_run"), "retrieval_run table required");
        assertTrue(sql.contains("CREATE TABLE retrieval_selection"), "retrieval_selection table required");
        assertTrue(sql.contains("slot_id"), "slot id column required");
        assertTrue(sql.contains("effective_weight"), "effective weight column required");
        assertTrue(sql.contains("tie_break"), "tie-break column required");
    }

    @Test
    void migrationSupportsDegradedRuns() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("'DEGRADED'"), "DEGRADED status must be allowed");
        assertTrue(sql.contains("degraded_reason"), "degraded reason column required");
    }

    @Test
    void migrationIndexesWeightOrderedLookupByRunId() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("ix_retrieval_selection_run_weight"),
                "weight-ordered index by run id required");
        assertTrue(sql.contains("effective_weight DESC"),
                "index must order by descending effective weight");
    }

    @Test
    void migrationKeepsReferentialIntegrityForRetention() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("FOREIGN KEY (run_id)"), "selection must reference its run");
        assertTrue(sql.contains("ON DELETE CASCADE"),
                "retention purge must not orphan selections");
    }
}
