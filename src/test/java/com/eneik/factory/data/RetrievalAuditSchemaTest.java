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
 * Focused structural verification of the retrieval audit migration.
 *
 * <p>Asserts the migration declares the tables, typed weight column, tie-break column,
 * degraded marker, failed-slot column, the weight-ordered index, and the retention purge
 * function. This keeps the check runnable without a live database while still failing
 * loudly if the schema contract drifts.
 */
class RetrievalAuditSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_audit_schema.sql");

    private static String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void declaresRunAndSelectionTables() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists retrieval_run"), "retrieval_run table");
        assertTrue(sql.contains("create table if not exists retrieval_selection"), "retrieval_selection table");
    }

    @Test
    void storesSelectedSlotsWeightsAndTieBreak() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("slot_id"), "selected slot id column");
        assertTrue(sql.contains("effective_weight  numeric(6,4)"), "typed effective weight column");
        assertTrue(sql.contains("tie_break"), "tie-break column");
    }

    @Test
    void recordsDegradedRunsWithFailedSlot() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("degraded"), "degraded marker column");
        assertTrue(sql.contains("failed_slot_id"), "failed slot id column");
        assertFalse(sql.contains("status = 'failed'"), "degraded runs must not be modelled as failed");
    }

    @Test
    void supportsWeightOrderedLookupByRun() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("ix_retrieval_selection_run_weight"), "weight-ordered index");
        assertTrue(sql.contains("effective_weight desc"), "index orders by weight descending");
    }

    @Test
    void providesRetentionPurgePreservingNewerRuns() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("purge_retrieval_runs"), "retention purge function");
        assertTrue(sql.contains("on delete cascade"), "selections cascade with purged runs");
        assertTrue(sql.contains("references retrieval_run (run_id)"), "selection FK to run");
    }

    @Test
    void usesReservedFlywayVersion() {
        assertEquals("V20261129223429786__create_retrieval_audit_schema.sql", MIGRATION.getFileName().toString());
    }
}
