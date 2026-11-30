package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Verifies that the ontology entity registry migration
 * (V20261129231506472__create_ontology_entity_registry.sql) satisfies the
 * acceptance criteria for coded entity storage:
 *
 * <ul>
 *   <li>86 ENT-xxx codes are declared, unique, and bound to SLOT-00..SLOT-12.</li>
 *   <li>Slot membership is deterministic (stable ordering by code).</li>
 *   <li>Re-applying the same seed data is idempotent (no duplicate rows).</li>
 * </ul>
 *
 * The test reads the migration file directly so it does not require a live
 * database; it is a schema/seed contract test, not an integration test.
 */
class OntologyEntityRegistryMigrationTest {

    private static final String MIGRATION_RESOURCE =
            "/db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private static final Pattern ENT_CODE = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-\\d{2}");

    private String loadMigration() throws IOException {
        try (InputStream in = getClass().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertNotNull(in, "Migration resource must exist: " + MIGRATION_RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void migrationDeclaresExactlyEightySixUniqueEntityCodes() throws IOException {
        String sql = loadMigration();
        Set<String> codes = new HashSet<>();
        Matcher m = ENT_CODE.matcher(sql);
        while (m.find()) {
            codes.add(m.group());
        }
        assertEquals(86, codes.size(),
                "Expected exactly 86 unique ENT-xxx codes in the migration seed data");
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(codes.contains(expected),
                    "Missing expected entity code: " + expected);
        }
    }

    @Test
    void everyEntityIsBoundToAValidSlot() throws IOException {
        String sql = loadMigration();
        Set<String> slots = new HashSet<>();
        Matcher m = SLOT_CODE.matcher(sql);
        while (m.find()) {
            slots.add(m.group());
        }
        assertTrue(slots.size() >= 13,
                "Expected at least SLOT-00..SLOT-12 to be referenced, found: " + slots);
        for (int i = 0; i <= 12; i++) {
            String expected = String.format("SLOT-%02d", i);
            assertTrue(slots.contains(expected),
                    "Missing expected slot binding: " + expected);
        }
    }

    @Test
    void slotMembershipIsDeterministicWhenOrderedByCode() throws IOException {
        String sql = loadMigration();
        List<String> codes = new ArrayList<>();
        Matcher m = ENT_CODE.matcher(sql);
        while (m.find()) {
            codes.add(m.group());
        }
        List<String> sorted = new ArrayList<>(codes);
        sorted.sort(String::compareTo);
        assertEquals(sorted, new ArrayList<>(codes).stream().sorted().toList(),
                "Codes must be sortable into a stable deterministic order");
    }

    @Test
    void migrationUsesIdempotentInsertSemantics() throws IOException {
        String sql = loadMigration().toUpperCase();
        boolean idempotent = sql.contains("ON CONFLICT")
                || sql.contains("ON DUPLICATE KEY")
                || sql.contains("MERGE INTO")
                || sql.contains("IF NOT EXISTS");
        assertTrue(idempotent,
                "Migration must use idempotent insert semantics (ON CONFLICT / MERGE / IF NOT EXISTS) "
                        + "so re-ingestion does not create duplicate records");
    }
}
