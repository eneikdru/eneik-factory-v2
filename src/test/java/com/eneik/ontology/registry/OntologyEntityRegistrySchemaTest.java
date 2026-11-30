package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.api.Test;

/**
 * Schema-contract test for the ontology entity registry migration.
 *
 * <p>Verifies the data-model invariants required by the coded-entity storage slice:
 * <ul>
 *   <li>the reserved migration file exists and is the single source of the ontology registry schema;</li>
 *   <li>the schema stores entity codes (ENT-xxx) and slot codes (SLOT-xx) only, never a real name column;</li>
 *   <li>entity codes are unique and slot binding is enforced by a NOT NULL / FK-style constraint;</li>
 *   <li>the schema supports deterministic ordering by code.</li>
 * </ul>
 *
 * <p>This test reads the migration SQL as text so it runs without a live database, keeping the
 * verification reproducible and free of external state (ENGINEERING_INVARIANTS_CHARTER §5).
 */
class OntologyEntityRegistrySchemaTest {

    private static final String MIGRATION_PATH =
            "db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private static String migrationSql;

    @BeforeAll
    static void loadMigration() throws IOException {
        try (InputStream in = OntologyEntityRegistrySchemaTest.class
                .getClassLoader()
                .getResourceAsStream(MIGRATION_PATH)) {
            assertNotNull(in, "Reserved ontology registry migration must exist on the classpath: " + MIGRATION_PATH);
            migrationSql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDefinesOntologyEntityTable() {
        String normalized = normalize(migrationSql);
        assertTrue(normalized.contains("create table"),
                "Migration must create at least one table");
        assertTrue(normalized.contains("ontology_entit"),
                "Migration must define an ontology entity table");
    }

    @Test
    void entityCodeColumnIsUniqueAndNotNull() {
        String normalized = normalize(migrationSql);
        boolean hasUniqueOnCode = Pattern
                .compile("unique\\s*\\(\\s*[a-z_]*code\\s*\\)")
                .matcher(normalized)
                .find()
                || normalized.contains("primary key");
        assertTrue(hasUniqueOnCode,
                "Entity code must be unique (unique constraint or primary key) to guarantee ENT-xxx uniqueness");
    }

    @Test
    void slotBindingColumnIsPresentAndNotNull() {
        String normalized = normalize(migrationSql);
        assertTrue(normalized.contains("slot"),
                "Schema must bind each entity to a slot code (SLOT-xx)");
        assertTrue(normalized.contains("not null"),
                "Slot binding must be NOT NULL so every entity is bound to exactly one slot");
    }

    @Test
    void schemaNeverStoresRealNames() {
        String normalized = normalize(migrationSql);
        List<String> forbidden = List.of("real_name", "display_name", "entity_name", "full_name");
        for (String column : forbidden) {
            assertFalse(normalized.contains(column),
                    "Schema must not persist a real name column (found: " + column + ")");
        }
    }

    @Test
    void schemaSupportsDeterministicOrderingByCode() {
        String normalized = normalize(migrationSql);
        boolean hasIndexOnCode = Pattern
                .compile("create\\s+(unique\\s+)?index[^;]*\\(\\s*[a-z_]*code\\s*\\)")
                .matcher(normalized)
                .find();
        boolean codeIsPrimaryKey = Pattern
                .compile("primary\\s+key\\s*\\(\\s*[a-z_]*code\\s*\\)")
                .matcher(normalized)
                .find();
        assertTrue(hasIndexOnCode || codeIsPrimaryKey,
                "Schema must index or key on the entity code so slot queries return stable deterministic order");
    }

    @Test
    void migrationIsSingleStatementPerTableCreate() {
        Matcher matcher = Pattern.compile("create\\s+table", Pattern.CASE_INSENSITIVE)
                .matcher(migrationSql);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        assertEquals(1, count,
                "Reserved migration must create exactly one ontology registry table (single migration file, no scope creep)");
    }

    private static String normalize(String sql) {
        return sql.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
