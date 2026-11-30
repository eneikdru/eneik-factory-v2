package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Contract test for the ontology entity registry migration.
 *
 * <p>Verifies the DDL carries the constraints that make the acceptance criteria
 * structurally true: unique ENT-xxx codes, slot binding to SLOT-00..SLOT-12,
 * code-only storage (no real-name column), and the T1 hard ceiling of 1.5.
 */
class OntologyEntityRegistryMigrationTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql");

    private String ddl() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8);
    }

    @Test
    void migrationCreatesOntologyEntityRegistryTable() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("CREATE TABLE ontology_entity_registry"),
                "migration must create ontology_entity_registry");
    }

    @Test
    void entityCodeIsUniqueAndFormatConstrained() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("UNIQUE (entity_code)"),
                "entity_code must be unique so re-ingestion cannot duplicate records");
        assertTrue(sql.contains("'^ENT-[0-9]{3}$'"),
                "entity_code must be constrained to the ENT-xxx code format");
    }

    @Test
    void slotCodeIsConstrainedToSlot00ThroughSlot12() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("'^SLOT-(0[0-9]|1[0-2])$'"),
                "slot_code must be constrained to SLOT-00..SLOT-12");
    }

    @Test
    void t1HardCeilingIsEnforcedInSchema() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("tier <> 'T1' OR max_weight <= 1.5"),
                "T1 must never exceed the 1.5 hard ceiling at the storage layer");
    }

    @Test
    void noRealNameColumnIsPersisted() throws IOException {
        String sql = ddl().toLowerCase();
        assertFalse(sql.contains("entity_name"), "no entity_name column may be persisted");
        assertFalse(sql.contains("real_name"), "no real_name column may be persisted");
        assertFalse(sql.contains("display_name"), "no display_name column may be persisted");
    }

    @Test
    void slotLookupIndexIsDeterministic() throws IOException {
        String sql = ddl();
        assertTrue(sql.contains("ON ontology_entity_registry (slot_code, entity_code)"),
                "slot lookup index must order by slot_code then entity_code for stable ordering");
        assertEquals(1, countOccurrences(sql, "CREATE TABLE"),
                "migration must create exactly one table");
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
