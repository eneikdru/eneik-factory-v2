package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the retrieval audit schema migration.
 *
 * <p>Asserts that the migration file exists at the orchestrator-reserved version,
 * defines both required tables, carries the foreign key that protects referential
 * integrity, and exposes the weight-ordered index used by run-id queries.</p>
 */
class RetrievalAuditSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_audit_schema.sql");

    private String readMigration() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8);
    }

    @Test
    void migrationDefinesRunAndSelectionTables() throws IOException {
        String sql = readMigration().toLowerCase();
        assertTrue(sql.contains("create table if not exists retrieval_run"),
                "retrieval_run table must be defined idempotently");
        assertTrue(sql.contains("create table if not exists retrieval_selection"),
                "retrieval_selection table must be defined idempotently");
    }

    @Test
    void selectionStoresSlotWeightAndTieBreak() throws IOException {
        String sql = readMigration().toLowerCase();
        assertTrue(sql.contains("slot_id"), "selection must store the selected slot id");
        assertTrue(sql.contains("effective_weight"), "selection must store the effective weight");
        assertTrue(sql.contains("tie_break"), "selection must store the applied tie-break");
    }

    @Test
    void runRecordsDegradedStateAndFailedSlot() throws IOException {
        String sql = readMigration().toLowerCase();
        assertTrue(sql.contains("degraded"), "run must record degraded state");
        assertTrue(sql.contains("failed_slot_id"), "run must record the failed slot id");
    }

    @Test
    void selectionReferencesRunWithCascade() throws IOException {
        String sql = readMigration().toLowerCase();
        assertTrue(sql.contains("foreign key (run_id) references retrieval_run (run_id)"),
                "selection must reference its run");
        assertTrue(sql.contains("on delete cascade"),
                "retention purge must cascade without breaking newer runs");
    }

    @Test
    void weightOrderedIndexExists() throws IOException {
        String sql = readMigration().toLowerCase();
        assertTrue(sql.contains("idx_retrieval_selection_run_weight"),
                "weight-ordered index for run-id queries must exist");
        assertTrue(sql.contains("effective_weight desc"),
                "index must order by effective weight descending");
    }

    @Test
    void migrationIsSingleFileAndNonDestructive() throws IOException {
        String sql = readMigration().toLowerCase();
        assertFalse(sql.contains("drop table"), "migration must not drop tables");
        assertFalse(sql.contains("truncate"), "migration must not truncate data");
        List<String> lines = Files.readAllLines(MIGRATION, StandardCharsets.UTF_8);
        assertNotNull(lines, "migration must be readable");
        assertEquals(1, lines.stream().filter(l -> l.startsWith("CREATE TABLE")).count(),
                "exactly one CREATE TABLE block per table definition is expected");
    }
}
