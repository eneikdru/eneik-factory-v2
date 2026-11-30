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
 * Focused contract test for the retrieval audit migration.
 *
 * <p>Asserts the DDL contract that the acceptance criteria depend on: the run header
 * carries degraded state and the failed slot id, the selection rows carry slot id,
 * effective weight and tie-break, and the run/selection relationship is enforced by a
 * foreign key so retention purges cannot orphan newer runs.
 */
class RetrievalAuditSchemaMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223429786__create_retrieval_audit_schema.sql";

    private String migrationSql() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void migrationDefinesRunHeaderWithDegradedState() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table retrieval_run"), "retrieval_run table must exist");
        assertTrue(sql.contains("status"), "run must carry a status column");
        assertTrue(sql.contains("'degraded'"), "run status must allow a degraded value");
        assertTrue(sql.contains("failed_slot_id"), "run must record the failed slot id");
        assertTrue(sql.contains("primary key (run_id)"), "run id must be the primary key");
    }

    @Test
    void migrationDefinesSelectionWithWeightsAndTieBreak() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table retrieval_selection"),
                "retrieval_selection table must exist");
        assertTrue(sql.contains("slot_id"), "selection must record the slot id");
        assertTrue(sql.contains("effective_weight"), "selection must record the effective weight");
        assertTrue(sql.contains("tie_break"), "selection must record the applied tie-break");
        assertTrue(sql.contains("decimal(6,3)"), "weights must use an exact decimal type");
    }

    @Test
    void migrationEnforcesReferentialIntegrityForRetention() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("foreign key (run_id) references retrieval_run (run_id)"),
                "selections must reference their run");
        assertTrue(sql.contains("on delete cascade"),
                "retention purge must not orphan selection rows");
    }

    @Test
    void migrationProvidesWeightOrderedLookupByRun() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("ix_retrieval_selection_run_weight"),
                "a run-scoped weight index must exist for ordered history reads");
        assertTrue(sql.contains("effective_weight desc"),
                "the run-scoped index must order by effective weight descending");
    }

    @Test
    void migrationUsesReservedVersionOnly() throws IOException {
        assertEquals("V20261129223429786__create_retrieval_audit_schema.sql",
                MIGRATION.substring(MIGRATION.lastIndexOf('/') + 1),
                "the migration must use the orchestrator-reserved version");
    }
}
