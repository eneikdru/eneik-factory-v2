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
 * Focused contract test for the evidence baseline migration.
 *
 * <p>Asserts the storage contract required by the measurement-evidence JTBD without
 * standing up a database: the single reserved migration file must exist and must
 * declare the columns and constraints the evidence records depend on.</p>
 */
class EvidenceBaselineSchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private String migrationSql() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        }
    }

    @Test
    void migrationDeclaresDispatchAttemptEvidenceColumns() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists dispatch_attempt"),
                "dispatch_attempt table must be declared idempotently");
        for (String column : new String[] {
                "worker_id",
                "duration_millis",
                "outcome",
                "config_version",
                "config_window_id",
                "task_identity",
                "correlation_id",
                "task_input_ref"}) {
            assertTrue(sql.contains(column),
                    "dispatch_attempt must store column: " + column);
        }
    }

    @Test
    void migrationDeclaresAbArmOutcomeEvidenceColumns() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("create table if not exists ab_arm_outcome"),
                "ab_arm_outcome table must be declared idempotently");
        assertTrue(sql.contains("unique (correlation_id, arm)"),
                "both A/B arms must be uniquely keyed under one correlation id");
        assertTrue(sql.contains("task_input_ref"),
                "A/B outcomes must reference the identical task input");
    }

    @Test
    void migrationLinksRequeuedAttemptsToOneTaskIdentity() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("ix_dispatch_attempt_task_identity"),
                "requeued attempts must be indexed by task identity");
        assertTrue(sql.contains("attempt_ordinal"),
                "attempt ordinal must be stored to order retries");
    }

    @Test
    void migrationSupportsCompleteConfigurationWindowQueries() throws IOException {
        String sql = migrationSql();
        assertTrue(sql.contains("ix_dispatch_attempt_config_window"),
                "calibration must be able to filter by configuration window");
        assertTrue(sql.contains("ix_ab_arm_outcome_config_window"),
                "A/B calibration must be able to filter by configuration window");
    }

    @Test
    void migrationIsIdempotentAndSingleVersioned() throws IOException {
        String sql = migrationSql();
        assertEquals(2, countOccurrences(sql, "create table if not exists"),
                "exactly two evidence tables are created by this migration");
        assertTrue(sql.contains("check (duration_millis >= 0)"),
                "durations must be non-negative");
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
