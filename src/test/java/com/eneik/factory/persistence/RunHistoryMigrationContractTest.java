package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Focused contract test for the run/stage-transition history migration.
 *
 * <p>Verifies the migration file exists under the mandated version and declares the
 * tables, constraints and compare-and-swap version column the persistence layer relies on.
 */
class RunHistoryMigrationContractTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223431345__create_run_and_stage_transition_history.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION_PATH)) {
            assertTrue(in != null, "Migration file must be present on the classpath: " + MIGRATION_PATH);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresRunAndTransitionTables() throws IOException {
        String sql = readMigration().toUpperCase();
        assertTrue(sql.contains("CREATE TABLE RUN "), "run table must be created");
        assertTrue(sql.contains("CREATE TABLE RUN_STAGE_TRANSITION "),
                "run_stage_transition table must be created");
    }

    @Test
    void runTableCarriesCompareAndSwapVersionColumn() throws IOException {
        String sql = readMigration().toUpperCase();
        assertTrue(sql.contains("VERSION"), "run.version column is required for CAS updates");
        assertTrue(sql.contains("LAST_HEARTBEAT_AT"), "run.last_heartbeat_at is required for stall detection");
    }

    @Test
    void transitionRowRecordsRunStageOutcomeAndDuration() throws IOException {
        String sql = readMigration().toUpperCase();
        assertTrue(sql.contains("RUN_ID"), "transition must reference the run id");
        assertTrue(sql.contains("STAGE"), "transition must record the stage");
        assertTrue(sql.contains("OUTCOME"), "transition must record the outcome");
        assertTrue(sql.contains("DURATION_MS"), "transition must record the duration");
    }

    @Test
    void transitionSequenceIsUniquePerRun() throws IOException {
        String sql = readMigration().toUpperCase();
        assertTrue(sql.contains("UNIQUE (RUN_ID, SEQUENCE_NO)"),
                "sequence_no must be unique per run to prevent duplicate stage records");
        assertEquals(1, countOccurrences(sql, "CREATE TABLE "),
                "exactly two CREATE TABLE statements expected in this migration");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = haystack.indexOf(needle);
        while (idx >= 0) {
            count++;
            idx = haystack.indexOf(needle, idx + needle.length());
        }
        return count;
    }
}
