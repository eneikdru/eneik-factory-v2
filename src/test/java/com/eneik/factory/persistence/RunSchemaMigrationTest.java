package com.eneik.factory.persistence;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run/stage-transition schema contract declared by the Flyway migration.
 *
 * <p>This test intentionally does not depend on the Flyway Java API: Flyway is not a
 * declared dependency of this module, and the schema contract can be asserted directly
 * against the migration SQL that ships on the classpath.
 */
class RunSchemaMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129223431345__create_run_and_stage_transition.sql";

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(in, "Migration resource must be on the classpath: " + MIGRATION_RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresRunTableWithCasVersionColumn() throws IOException {
        String sql = readMigration().toUpperCase();
        assertTrue(sql.contains("CREATE TABLE RUN"), "run table must be created");
        assertTrue(sql.contains("VERSION"), "run table must expose a version column for CAS updates");
        assertTrue(sql.contains("LAST_HEARTBEAT"), "run table must track heartbeat for stall detection");
    }

    @Test
    void migrationDeclaresStageTransitionHistory() throws IOException {
        String sql = readMigration().toUpperCase();
        assertTrue(sql.contains("CREATE TABLE RUN_STAGE_TRANSITION"),
                "stage transition history table must be created");
        assertTrue(sql.contains("RUN_ID"), "transition must reference its run");
        assertTrue(sql.contains("STAGE"), "transition must record the stage");
        assertTrue(sql.contains("OUTCOME"), "transition must record the outcome");
        assertTrue(sql.contains("DURATION_MS"), "transition must record the duration");
        assertTrue(sql.contains("UNIQUE (RUN_ID, SEQUENCE_NO)"),
                "transition sequence must be unique per run to prevent lost updates");
    }
}
