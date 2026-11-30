package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.retrieval.RetrievalRunRecord;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Focused checks for the retrieval audit schema slice: the migration file
 * exists under the reserved version, declares the two tables with the
 * required integrity constraints, and the run record enforces the
 * clean/degraded invariant in code as well as in the database.
 */
class RetrievalAuditSchemaTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration",
            "V20261129223429786__create_retrieval_audit_schema.sql");

    @Test
    void migrationDeclaresAuditTablesAndConstraints() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist");
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS retrieval_run"));
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS retrieval_selection"));
        assertTrue(sql.contains("FOREIGN KEY (run_id) REFERENCES retrieval_run (run_id) ON DELETE CASCADE"));
        assertTrue(sql.contains("effective_weight"));
        assertTrue(sql.contains("tie_break"));
        assertTrue(sql.contains("failed_slot_id"));
        assertTrue(sql.contains("degraded"));
    }

    @Test
    void cleanRunHasNoFailedSlot() {
        RetrievalRunRecord run = RetrievalRunRecord.clean("run-1", "a".repeat(64), "weight_desc");
        assertFalse(run.degraded());
        assertEquals(null, run.failedSlotId());
    }

    @Test
    void degradedRunCarriesFailedSlot() {
        RetrievalRunRecord run =
                RetrievalRunRecord.degraded("run-2", "b".repeat(64), "SLOT-07", "weight_desc");
        assertTrue(run.degraded());
        assertEquals("SLOT-07", run.failedSlotId());
    }

    @Test
    void degradedRunRejectsBlankSlot() {
        assertThrows(
                IllegalArgumentException.class,
                () -> RetrievalRunRecord.degraded("run-3", "c".repeat(64), "  ", "weight_desc"));
    }
}
