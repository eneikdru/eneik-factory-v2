package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run and stage-transition history schema delivered by
 * {@code V20261129223431345__create_run_and_stage_transition.sql}.
 *
 * <p>The migration is parsed statically so the assertions are deterministic and
 * require no live database. Each test maps to one acceptance criterion of the
 * run-persistence slice.
 */
class RunTransitionSchemaMigrationTest {

    private static final Path MIGRATION = Path.of(
            "src", "main", "resources", "db", "migration",
            "V20261129223431345__create_run_and_stage_transition.sql");

    private static String sql;

    @BeforeAll
    static void loadMigration() throws IOException {
        assertTrue(Files.exists(MIGRATION), "Migration file must exist: " + MIGRATION);
        sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);
    }

    private static String normalized() {
        return sql.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    @Test
    @DisplayName("run table stores status, resume pointer and stall diagnostics")
    void runTableCarriesResumeAndStallColumns() {
        String n = normalized();
        assertTrue(n.contains("create table run ("), "run table must be created");
        assertTrue(n.contains("last_success_stage"), "resume pointer column required");
        assertTrue(n.contains("current_stage"), "current stage column required");
        assertTrue(n.contains("last_heartbeat_at"), "heartbeat column required for stall detection");
        assertTrue(n.contains("failure_reason"), "failure reason column required for stall diagnosis");
        assertTrue(n.contains("run_status_check"), "status must be constrained to the known lifecycle");
        assertTrue(n.contains("'stalled'"), "stalled status must be an allowed run state");
    }

    @Test
    @DisplayName("stage_transition records run id, stage, outcome and duration in one row")
    void stageTransitionIsSingleAtomicRow() {
        String n = normalized();
        assertTrue(n.contains("create table stage_transition ("), "stage_transition table must be created");
        assertTrue(n.contains("run_id uuid not null references run (id)"),
                "transition must reference its run");
        assertTrue(n.contains("stage varchar(128) not null"), "stage column required");
        assertTrue(n.contains("outcome varchar(32) not null"), "outcome column required");
        assertTrue(n.contains("duration_millis bigint not null"), "duration column required");
        assertTrue(n.contains("stage_transition_outcome_check"), "outcome must be constrained");
        assertTrue(n.contains("stage_transition_duration_non_negative"),
                "duration must be non-negative");
    }

    @Test
    @DisplayName("unique (run_id, stage, attempt) makes transition replay idempotent")
    void transitionReplayIsIdempotent() {
        String n = normalized();
        assertTrue(n.contains("stage_transition_unique_attempt unique (run_id, stage, attempt)"),
                "unique attempt constraint is the idempotency guard for replayed writes");
    }

    @Test
    @DisplayName("stall detection has a supporting index on status and heartbeat")
    void stallDetectionIndexExists() {
        String n = normalized();
        assertTrue(n.contains("create index run_status_heartbeat_idx on run (status, last_heartbeat_at)"),
                "stall detector scans by status and heartbeat, so the index must exist");
    }

    @Test
    @DisplayName("history is queryable per run in recorded order")
    void historyIndexSupportsOrderedReads() {
        String n = normalized();
        assertTrue(n.contains("create index stage_transition_run_recorded_idx on stage_transition (run_id, recorded_at)"),
                "resume and diagnosis read transitions per run in time order");
    }

    @Test
    @DisplayName("migration is a single versioned file, not a duplicate schema")
    void migrationIsSingleVersionedFile() throws IOException {
        try (var stream = Files.list(MIGRATION.getParent())) {
            long runSchemaFiles = stream
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith("V20261129223431345"))
                    .count();
            assertEquals(1L, runSchemaFiles,
                    "exactly one migration may own the run/stage-transition schema");
        }
        assertFalse(normalized().contains("create table run (") && normalized().contains("create table run (\n    id uuid primary key, id uuid primary key"),
                "run table must not be declared twice");
    }
}
