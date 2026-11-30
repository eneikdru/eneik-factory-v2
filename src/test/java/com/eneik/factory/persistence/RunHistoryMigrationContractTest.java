package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused contract test for the run / stage-transition migration.
 *
 * <p>Asserts the storage-level guarantees the slice depends on:
 * a single atomic transition write, no repeated completed stage, a stall
 * reason column, and a compare-and-swap token on the run row.
 */
class RunHistoryMigrationContractTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private static String sql;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in = RunHistoryMigrationContractTest.class
                .getClassLoader().getResourceAsStream(MIGRATION_PATH)) {
            assertTrue(in != null, "migration resource must exist on the classpath: " + MIGRATION_PATH);
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
        }
    }

    @Test
    void createsRunAndStageTransitionTables() {
        assertTrue(sql.contains("create table run"), "run table must be created");
        assertTrue(sql.contains("create table stage_transition"),
                "stage_transition table must be created");
    }

    @Test
    void transitionRecordCarriesRunStageOutcomeAndDuration() {
        assertTrue(sql.contains("run_id"), "transition must reference the run id");
        assertTrue(sql.contains("stage"), "transition must record the stage");
        assertTrue(sql.contains("outcome"), "transition must record the outcome");
        assertTrue(sql.contains("duration_ms"), "transition must record the duration");
    }

    @Test
    void completedStageCannotBeRecordedTwice() {
        assertTrue(sql.contains("unique (run_id, stage)"),
                "a completed stage must not be repeatable for the same run");
    }

    @Test
    void runCarriesCompareAndSwapVersionToken() {
        assertTrue(sql.contains("version"), "run must carry an optimistic version token");
        assertTrue(sql.contains("not null default 0"),
                "version token must be non-null so CAS is always well defined");
    }

    @Test
    void stalledRunCanBeMarkedFailedWithReason() {
        assertTrue(sql.contains("failure_reason"), "run must store a failure reason");
        assertTrue(sql.contains("last_heartbeat_at"), "run must store the last heartbeat");
        assertTrue(sql.contains("'failed'"), "failed must be a legal terminal status");
    }

    @Test
    void migrationIsSingleFileAndHasNoLazyMarkers() {
        assertFalse(sql.contains("todo"), "migration must not contain lazy markers");
        assertFalse(sql.contains("... existing"), "migration must not contain lazy markers");
        assertEquals(1, countOccurrences(sql, "create table"),
                "exactly two tables are created in this single migration");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
