package com.eneik.factory.v2.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run / stage_transition schema contract that {@link RunStore} depends on.
 *
 * <p>Reads the migration file directly so the check is deterministic and needs no
 * live database. Guards the columns, constraints and CAS-relevant status column
 * against silent regression.
 */
class RunSchemaMigrationTest {

    private static final Path MIGRATION_DIR = Path.of("src/main/resources/db/migration");
    private static final String VERSION = "V20261129223431345";

    private static String migrationSql() throws IOException {
        try (Stream<Path> files = Files.list(MIGRATION_DIR)) {
            List<Path> matches = files
                    .filter(p -> p.getFileName().toString().startsWith(VERSION + "__"))
                    .collect(Collectors.toList());
            assertEquals(1, matches.size(),
                    "exactly one migration must carry the reserved version " + VERSION);
            return Files.readString(matches.get(0), StandardCharsets.UTF_8)
                    .toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void migrationCreatesRunTableWithResumeAndStallColumns() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists run"),
                "run table must be created idempotently");
        assertTrue(sql.contains("last_success_stage"),
                "run must persist last_success_stage for resume");
        assertTrue(sql.contains("last_heartbeat_at"),
                "run must persist last_heartbeat_at for stall detection");
        assertTrue(sql.contains("failure_reason"),
                "run must persist failure_reason for stall diagnosis");
        assertTrue(sql.contains("status"),
                "run must persist status for compare-and-swap transitions");
    }

    @Test
    void migrationCreatesStageTransitionWithAtomicUniqueAttempt() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists stage_transition"),
                "stage_transition table must be created idempotently");
        assertTrue(sql.contains("unique (run_id, stage, attempt)"),
                "unique (run_id, stage, attempt) makes transition writes idempotent");
        assertTrue(sql.contains("duration_millis"),
                "transition must record duration");
        assertTrue(sql.contains("outcome"),
                "transition must record outcome");
        assertTrue(sql.contains("references run (id)"),
                "transition must reference its run");
    }

    @Test
    void migrationConstrainsStatusAndOutcomeDomains() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("'stalled'"),
                "run status domain must include STALLED for stall detection");
        assertTrue(sql.contains("'succeeded'"),
                "stage outcome domain must include SUCCEEDED for resume");
    }
}
