package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Focused contract test for the retrieval audit migration.
 *
 * <p>The migration is the only artifact this slice delivers, so the test asserts the
 * structural guarantees the acceptance criteria depend on: the run table carries the
 * degraded marker and failed slot id, the selection table carries effective weight and
 * tie-break, the weight-ordered index exists, and the foreign key cascades on delete so
 * retention purges cannot orphan newer runs.
 */
class RetrievalAuditSchemaMigrationTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223429786__create_retrieval_audit_schema.sql";

    private String migrationSql() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION_PATH)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION_PATH);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationCreatesBothAuditTables() throws IOException {
        String sql = migrationSql().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("create table retrieval_run"), "retrieval_run table must be created");
        assertTrue(
                sql.contains("create table retrieval_selection"),
                "retrieval_selection table must be created");
    }

    @Test
    void runTableRecordsDegradedStateAndFailedSlot() throws IOException {
        String sql = migrationSql().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("failed_slot_id"), "run must record the failed slot id");
        assertTrue(sql.contains("'degraded'"), "run status must allow a degraded value");
        assertTrue(
                sql.contains("ck_retrieval_run_degraded_has_failed_slot"),
                "degraded runs must be constrained to carry a failed slot id");
    }

    @Test
    void selectionTableRecordsWeightAndTieBreak() throws IOException {
        String sql = migrationSql().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("effective_weight"), "selection must store the effective weight");
        assertTrue(sql.contains("tie_break"), "selection must store the applied tie-break");
        assertTrue(sql.contains("slot_id"), "selection must store the selected slot id");
    }

    @Test
    void weightOrderedLookupByRunIsIndexed() throws IOException {
        String sql = migrationSql().toLowerCase(Locale.ROOT);
        assertTrue(
                sql.contains("ix_retrieval_selection_run_weight"),
                "weight-ordered lookup by run id must be indexed");
        assertTrue(
                sql.contains("effective_weight desc"),
                "the lookup index must order by descending effective weight");
    }

    @Test
    void retentionPurgeCannotOrphanNewerRuns() throws IOException {
        String sql = migrationSql().toLowerCase(Locale.ROOT);
        assertTrue(
                sql.contains("on delete cascade"),
                "deleting an expired run must cascade to its selections");
        assertEquals(
                1,
                countOccurrences(sql, "references retrieval_run (id)"),
                "exactly one foreign key must reference retrieval_run");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }
}
