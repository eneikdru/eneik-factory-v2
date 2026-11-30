package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Schema-level verification for the coded ontology entity registry.
 *
 * <p>Asserts that the single reserved Flyway migration
 * {@code V20261129231506472__create_ontology_entity_registry.sql} defines the
 * storage contract required by the ingestion slice: a table keyed by an
 * {@code ENT-xxx} code, bound to a {@code SLOT-xx} slot, with a uniqueness
 * constraint on the code so that re-ingestion is idempotent at the storage
 * layer.
 *
 * <p>This test intentionally inspects the migration text rather than spinning
 * up a database: the project's other schema tests follow the same pattern and
 * the goal here is to guard the contract, not to re-test Flyway itself.
 */
class OntologyEntityRegistrySchemaTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql");

    private static final Pattern CREATE_TABLE =
            Pattern.compile("create\\s+table\\s+(?:if\\s+not\\s+exists\\s+)?([a-z0-9_]+)",
                    Pattern.CASE_INSENSITIVE);

    private static String readMigration() throws IOException {
        assertTrue(Files.exists(MIGRATION), "Reserved migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8);
    }

    @Test
    void migrationDefinesExactlyOneOntologyEntityTable() throws IOException {
        String sql = readMigration();
        Matcher m = CREATE_TABLE.matcher(sql);
        int tables = 0;
        String tableName = null;
        while (m.find()) {
            tables++;
            tableName = m.group(1).toLowerCase(Locale.ROOT);
        }
        assertEquals(1, tables, "Migration must create exactly one table (subtraction-first)");
        assertNotNull(tableName);
        assertTrue(tableName.contains("ontology") || tableName.contains("entity"),
                "Table name should reflect ontology entity storage, was: " + tableName);
    }

    @Test
    void codeColumnIsUniqueAndNotNull() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("code"), "Migration must define a code column");
        assertTrue(sql.contains("unique"), "Code must be unique to make re-ingestion idempotent");
        assertTrue(sql.contains("not null"), "Coded fields must be NOT NULL");
    }

    @Test
    void slotBindingColumnIsPresent() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("slot"), "Migration must bind each entity to a SLOT-xx slot");
    }

    @Test
    void deterministicOrderingIsSupportedByAnIndexOrPrimaryKey() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        boolean hasPrimaryKey = sql.contains("primary key");
        boolean hasIndex = sql.contains("create index") || sql.contains("create unique index");
        assertTrue(hasPrimaryKey || hasIndex,
                "Registry queries by slot must be backed by a key or index for stable ordering");
    }

    @Test
    void migrationDoesNotPersistFreeTextNameColumns() throws IOException {
        String sql = readMigration().toLowerCase(Locale.ROOT);
        List<String> forbidden = List.of("real_name", "display_name", "entity_name", "full_name");
        for (String column : forbidden) {
            assertTrue(!sql.contains(column),
                    "Coded registry must never persist a real name column: " + column);
        }
    }
}
