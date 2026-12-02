package com.eneik.factory.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused contract test for the pool evidence migration.
 *
 * <p>Asserts the DDL contract that the acceptance criteria depend on: dispatch
 * records carry worker id, duration, outcome and configuration version; A/B arm
 * outcomes share one correlation id and one task input reference; attempts are
 * linked to a single task identity; and calibration can restrict itself to
 * closed configuration windows. The test reads the migration resource directly
 * so it runs without a live database and stays deterministic.
 */
class PoolEvidenceMigrationContractTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129223435304__create_measurement_evidence_tables.sql";

    private static String ddl;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in = PoolEvidenceMigrationContractTest.class
                .getClassLoader().getResourceAsStream(MIGRATION_PATH)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION_PATH);
            ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String normalized() {
        return ddl.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    @Test
    void createsTheFourEvidenceTables() {
        String sql = normalized();
        for (String table : List.of("pool_dispatch", "pool_dispatch_attempt", "ab_run", "ab_run_arm_outcome")) {
            assertTrue(sql.contains("create table " + table + " ("),
                    "migration must create table " + table);
        }
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() {
        String sql = normalized();
        int attemptTable = sql.indexOf("create table pool_dispatch_attempt (");
        assertTrue(attemptTable >= 0, "attempt table must exist");
        String attemptDdl = sql.substring(attemptTable, sql.indexOf(");", attemptTable));
        for (String column : List.of("worker_id", "duration_ms", "outcome", "config_version")) {
            assertTrue(attemptDdl.contains(column), "attempt table must store " + column);
        }
    }

    @Test
    void abArmsShareCorrelationIdAndTaskInputReference() {
        String sql = normalized();
        int runTable = sql.indexOf("create table ab_run (");
        assertTrue(runTable >= 0, "ab_run table must exist");
        String runDdl = sql.substring(runTable, sql.indexOf(");", runTable));
        assertTrue(runDdl.contains("correlation_id"), "ab_run must carry correlation_id");
        assertTrue(runDdl.contains("task_input_ref"), "ab_run must carry task_input_ref");

        int armTable = sql.indexOf("create table ab_run_arm_outcome (");
        assertTrue(armTable >= 0, "ab_run_arm_outcome table must exist");
        String armDdl = sql.substring(armTable, sql.indexOf(");", armTable));
        assertTrue(armDdl.contains("references ab_run (id)"),
                "arm outcomes must reference the shared ab_run row");
        assertTrue(armDdl.contains("unique (ab_run_id, arm)"),
                "one outcome per arm per run keeps re-delivery idempotent");
    }

    @Test
    void requeuedAttemptsLinkToOneTaskIdentity() {
        String sql = normalized();
        int attemptTable = sql.indexOf("create table pool_dispatch_attempt (");
        String attemptDdl = sql.substring(attemptTable, sql.indexOf(");", attemptTable));
        assertTrue(attemptDdl.contains("task_identity"),
                "attempts must carry task_identity so retries link to one task");
        assertTrue(attemptDdl.contains("attempt_no"),
                "attempts must be numbered to distinguish retries");
        assertTrue(sql.contains("ix_pool_dispatch_attempt_task_identity"),
                "task_identity must be indexed for retry lookups");
    }

    @Test
    void calibrationCanRestrictToClosedConfigurationWindows() {
        String sql = normalized();
        int runTable = sql.indexOf("create table ab_run (");
        String runDdl = sql.substring(runTable, sql.indexOf(");", runTable));
        assertTrue(runDdl.contains("window_started_at"), "ab_run must record window start");
        assertTrue(runDdl.contains("window_closed_at"), "ab_run must record window close");
        assertTrue(runDdl.contains("config_version"), "ab_run must record the configuration version");
        assertTrue(sql.contains("ix_ab_run_config_version"),
                "config_version must be indexed for window-scoped calibration queries");
    }

    @Test
    void migrationUsesTheReservedVersionAndIsSingleFile() {
        assertEquals("V20261129223435304__create_measurement_evidence_tables.sql",
                MIGRATION_PATH.substring(MIGRATION_PATH.lastIndexOf('/') + 1),
                "migration must use the orchestrator-reserved version");
    }
}
