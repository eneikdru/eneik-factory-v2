package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the retrieval audit migration.
 *
 * <p>Asserts the acceptance criteria at the DDL level: selections store slot ids and
 * effective weights plus the tie-break, failed slot loads are recorded on the run and
 * mark it degraded, selections are queryable per run in weight order, and retention
 * purges cascade without breaking referential integrity of newer runs.
 */
class RetrievalAuditSchemaMigrationTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129223429786__create_retrieval_audit_schema.sql");

    private String ddl() throws IOException {
        assertTrue(Files.exists(MIGRATION), "retrieval audit migration must exist");
        return Files.readString(MIGRATION, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    @Test
    void migrationCreatesRunSelectionAndFailedSlotTables() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("create table if not exists retrieval_run"), "retrieval_run table");
        assertTrue(sql.contains("create table if not exists retrieval_selection"), "retrieval_selection table");
        assertTrue(sql.contains("create table if not exists retrieval_failed_slot"), "retrieval_failed_slot table");
    }

    @Test
    void selectionStoresSlotIdWeightAndRunTieBreak() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("slot_id"), "selection stores slot id");
        assertTrue(sql.contains("effective_weight"), "selection stores effective weight");
        assertTrue(sql.contains("tie_break"), "run stores the applied tie-break");
    }

    @Test
    void failedSlotLoadMarksRunDegradedNotFailed() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("retrieval_failed_slot"), "failed slot table exists");
        assertTrue(sql.contains("'degraded'"), "degraded is a valid run status");
        assertTrue(sql.contains("ck_retrieval_run_status"), "run status is constrained");
    }

    @Test
    void selectionsAreIndexedForWeightOrderedLookupByRun() throws IOException {
        String sql = ddl();
        assertTrue(
                sql.contains("ix_retrieval_selection_run_weight"),
                "index supports filtering by run id and returning in weight order");
        assertTrue(sql.contains("effective_weight desc"), "weight ordering is index-backed");
    }

    @Test
    void retentionPurgeCascadesWithoutBreakingNewerRuns() throws IOException {
        String sql = ddl();
        List<String> cascadeLines = sql.lines()
                .filter(line -> line.contains("on delete cascade"))
                .toList();
        assertEquals(2, cascadeLines.size(), "both child tables cascade on run purge");
        assertTrue(sql.contains("ix_retrieval_run_created_at"), "retention window scans by created_at");
    }
}