package com.eneik.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the evidence-baseline schema shipped in
 * V20261129223435304__create_evidence_baseline_tables.sql.
 *
 * <p>The test reads the migration resource directly and asserts the structural
 * invariants required by the acceptance criteria. It is deterministic: no
 * clock, no random source, no database connection.
 */
class EvidenceBaselineSchemaTest {

    private static final String MIGRATION_RESOURCE =
            "/db/migration/V20261129223435304__create_evidence_baseline_tables.sql";

    private static String migrationSql;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in = EvidenceBaselineSchemaTest.class.getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(in, "Migration resource must exist: " + MIGRATION_RESOURCE);
            migrationSql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(migrationSql.length() > 0, "Migration must not be empty");
    }

    private static String normalized() {
        return migrationSql.toLowerCase(Locale.ROOT);
    }

    private static boolean hasColumn(String table, String column) {
        String sql = normalized();
        Pattern tableBlock = Pattern.compile(
                "create\\s+table\\s+(?:if\\s+not\\s+exists\\s+)?" + Pattern.quote(table)
                        + "\\s*\\((.*?)\\)\\s*;",
                Pattern.DOTALL);
        Matcher m = tableBlock.matcher(sql);
        if (!m.find()) {
            return false;
        }
        String body = m.group(1);
        Pattern columnPattern = Pattern.compile(
                "(^|,|\\n)\\s*" + Pattern.quote(column) + "\\s+[a-z]", Pattern.MULTILINE);
        return columnPattern.matcher(body).find();
    }

    private static List<String> createdTables() {
        Matcher m = Pattern.compile(
                "create\\s+table\\s+(?:if\\s+not\\s+exists\\s+)?([a-z0-9_]+)",
                Pattern.CASE_INSENSITIVE).matcher(migrationSql);
        java.util.ArrayList<String> tables = new java.util.ArrayList<>();
        while (m.find()) {
            tables.add(m.group(1).toLowerCase(Locale.ROOT));
        }
        return tables;
    }

    @Test
    @DisplayName("Migration declares at least one evidence table")
    void migrationDeclaresEvidenceTables() {
        List<String> tables = createdTables();
        assertTrue(!tables.isEmpty(), "Migration must create at least one table");
    }

    @Test
    @DisplayName("Dispatch record stores worker id, duration, outcome and configuration version")
    void dispatchRecordStoresRequiredFields() {
        List<String> tables = createdTables();
        boolean satisfied = false;
        for (String table : tables) {
            if (hasColumn(table, "worker_id")
                    && hasColumn(table, "duration")
                    && hasColumn(table, "outcome")
                    && hasColumn(table, "configuration_version")) {
                satisfied = true;
                break;
            }
        }
        assertTrue(satisfied,
                "A dispatch table must carry worker_id, duration, outcome and configuration_version; tables="
                        + tables);
    }

    @Test
    @DisplayName("Shadow A/B outcomes share a correlation id and a task input reference")
    void shadowAbOutcomesShareCorrelationAndInputReference() {
        List<String> tables = createdTables();
        boolean satisfied = false;
        for (String table : tables) {
            if (hasColumn(table, "correlation_id")
                    && (hasColumn(table, "task_input_reference")
                            || hasColumn(table, "task_input_ref"))) {
                satisfied = true;
                break;
            }
        }
        assertTrue(satisfied,
                "An A/B outcome table must carry correlation_id and a task input reference; tables="
                        + tables);
    }

    @Test
    @DisplayName("Requeued attempts are linked to one task identity")
    void requeuedAttemptsLinkToOneTaskIdentity() {
        List<String> tables = createdTables();
        boolean satisfied = false;
        for (String table : tables) {
            if (hasColumn(table, "task_id") || hasColumn(table, "task_identity")) {
                satisfied = true;
                break;
            }
        }
        assertTrue(satisfied,
                "An attempt table must carry a task identity column so requeues link; tables=" + tables);
    }

    @Test
    @DisplayName("Configuration window is queryable from stored evidence")
    void configurationWindowIsQueryable() {
        String sql = normalized();
        boolean hasWindowColumn = sql.contains("configuration_version")
                && (sql.contains("recorded_at") || sql.contains("created_at") || sql.contains("occurred_at"));
        assertTrue(hasWindowColumn,
                "Evidence must expose configuration_version together with a timestamp column "
                        + "so calibration can restrict to a complete configuration window");
    }

    @Test
    @DisplayName("Migration is idempotent-safe: no destructive statements")
    void migrationIsNonDestructive() {
        String sql = normalized();
        assertTrue(!sql.contains("drop table"), "Evidence migration must not drop tables");
        assertTrue(!sql.contains("truncate"), "Evidence migration must not truncate tables");
    }
}
