package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the ontology entity registry migration.
 *
 * <p>Asserts that the migration declares the coded-entity columns and the
 * integrity constraints required by the slice: unique code, slot binding,
 * and weight bounds. No real names may be stored.
 */
class OntologyEntityRegistrySchemaTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql");

    private String migrationSql() throws IOException {
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        return Files.readString(MIGRATION, StandardCharsets.UTF_8);
    }

    @Test
    void migrationDeclaresCodedEntityColumns() throws IOException {
        String sql = migrationSql().toLowerCase();
        assertTrue(sql.contains("create table if not exists ontology_entity_registry"),
                "must create ontology_entity_registry idempotently");
        assertTrue(sql.contains("code varchar(16) primary key"),
                "code must be the primary key (unique ENT-xxx)");
        assertTrue(sql.contains("slot varchar(16) not null"),
                "slot must be a non-null coded binding");
        assertTrue(sql.contains("base_weight numeric(6,3) not null"),
                "base_weight must be a typed numeric column");
        assertTrue(sql.contains("max_weight numeric(6,3) not null"),
                "max_weight must be a typed numeric column");
    }

    @Test
    void migrationEnforcesCodeAndSlotFormats() throws IOException {
        String sql = migrationSql().toLowerCase();
        assertTrue(sql.contains("chk_ontology_entity_code"),
                "must constrain code to ENT-xxx form");
        assertTrue(sql.contains("chk_ontology_entity_slot"),
                "must constrain slot to SLOT-xx form");
        assertTrue(sql.contains("chk_ontology_entity_weights"),
                "must constrain weight bounds");
    }

    @Test
    void migrationDoesNotPersistRealNames() throws IOException {
        String sql = migrationSql().toLowerCase();
        assertFalse(sql.contains("name varchar"),
                "no free-text name column may be persisted");
        assertFalse(sql.contains("display_name"),
                "no display name column may be persisted");
    }
}
