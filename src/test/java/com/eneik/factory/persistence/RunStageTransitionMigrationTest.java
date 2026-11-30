package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Focused, deterministic verification of the run/stage-transition migration contract.
 *
 * <p>Asserts the DDL invariants the acceptance criteria depend on: an atomic transition
 * record carrying run id, stage, outcome and duration; a uniqueness guard that prevents a
 * completed stage from being recorded twice; a monotonic sequence for resume; a heartbeat
 * column for stall detection; and a version column enabling compare-and-swap updates.
 */
class RunStageTransitionMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDefinesRunAndStageTransitionTables() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE run"), "run table must be created");
        assertTrue(sql.contains("CREATE TABLE stage_transition"),
                "stage_transition table must be created");
    }

    @Test
    void transitionRecordCarriesRunStageOutcomeAndDuration() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("run_id"), "transition must reference the run id");
        assertTrue(sql.contains("stage"), "transition must record the stage");
        assertTrue(sql.contains("outcome"), "transition must record the outcome");
        assertTrue(sql.contains("duration_ms"), "transition must record the duration");
    }

    @Test
    void completedStageCannotBeRecordedTwice() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("UNIQUE (run_id, stage)"),
                "a stage must be recorded at most once per run");
    }

    @Test
    void resumeOrderingIsDurable() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("sequence_no"), "transitions need a monotonic sequence");
        assertTrue(sql.contains("UNIQUE (run_id, sequence_no)"),
                "sequence must be unique per run");
    }

    @Test
    void stallDetectionHasHeartbeatAndStatus() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("last_heartbeat"), "run must expose a heartbeat timestamp");
        assertTrue(sql.contains("failure_reason"), "run must be able to record a stall reason");
        assertTrue(sql.contains("'FAILED'"), "run status must allow a failed terminal state");
    }

    @Test
    void compareAndSwapIsSupportedByVersionColumn() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("version"), "run must carry a version column for CAS updates");
    }

    @Test
    void migrationIsAdditiveOnly() throws IOException {
        String sql = readMigration().toUpperCase();
        assertFalse(sql.contains("DROP TABLE"), "migration must not drop tables");
        assertFalse(sql.contains("DROP COLUMN"), "migration must not drop columns");
        assertFalse(sql.contains("TRUNCATE"), "migration must not truncate data");
    }
}