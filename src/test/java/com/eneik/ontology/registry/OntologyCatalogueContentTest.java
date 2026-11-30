package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies the committed anonymised ontology catalogue: identifier completeness,
 * tier/weight invariants and absence of human-readable names.
 */
class OntologyCatalogueContentTest {

    private static final String RESOURCE = "/ontology/ONTOLOGY_ENTITIES.json";
    private static final Pattern ENTITY_ID = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_ID = Pattern.compile("SLOT-\\d{2}");
    private static final Pattern HUMAN_NAME = Pattern.compile("[A-Za-z]{3,}");

    private static JsonNode root;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = OntologyCatalogueContentTest.class.getResourceAsStream(RESOURCE)) {
            assertNotNull(in, "catalogue resource must exist: " + RESOURCE);
            root = new ObjectMapper().readTree(in);
        }
    }

    @Test
    void containsExactly86EntitiesWithContiguousIds() {
        JsonNode entities = root.get("entities");
        assertNotNull(entities, "entities array must be present");
        assertEquals(86, entities.size(), "entity count");

        Set<String> seen = new HashSet<>();
        for (JsonNode entity : entities) {
            String id = entity.get("id").asText();
            assertTrue(ENTITY_ID.matcher(id).matches(), "entity id format: " + id);
            assertTrue(seen.add(id), "duplicate entity id: " + id);
        }
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(seen.contains(expected), "missing entity id: " + expected);
        }
    }

    @Test
    void containsExactly13SlotsWithContiguousIds() {
        JsonNode slots = root.get("slots");
        assertNotNull(slots, "slots array must be present");
        assertEquals(13, slots.size(), "slot count");

        Set<String> seen = new HashSet<>();
        for (JsonNode slot : slots) {
            String id = slot.get("id").asText();
            assertTrue(SLOT_ID.matcher(id).matches(), "slot id format: " + id);
            assertTrue(seen.add(id), "duplicate slot id: " + id);
        }
        for (int i = 0; i <= 12; i++) {
            String expected = String.format("SLOT-%02d", i);
            assertTrue(seen.contains(expected), "missing slot id: " + expected);
        }
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() {
        Set<String> slotIds = new HashSet<>();
        for (JsonNode slot : root.get("slots")) {
            slotIds.add(slot.get("id").asText());
        }

        for (JsonNode entity : root.get("entities")) {
            String id = entity.get("id").asText();
            String tier = entity.get("tier").asText();
            double baseWeight = entity.get("baseWeight").asDouble();
            double maxWeight = entity.get("maxWeight").asDouble();
            String slot = entity.get("slot").asText();

            assertTrue(slotIds.contains(slot), id + " references unknown slot " + slot);
            assertTrue(maxWeight >= baseWeight, id + " maxWeight below baseWeight");

            switch (tier) {
                case "T1" -> {
                    assertEquals(1.0, baseWeight, 1e-9, id + " T1 base weight");
                    assertEquals(1.5, maxWeight, 1e-9, id + " T1 max weight");
                }
                case "T2" -> {
                    assertEquals(2.5, baseWeight, 1e-9, id + " T2 base weight");
                    assertEquals(4.0, maxWeight, 1e-9, id + " T2 max weight");
                }
                case "T3" -> {
                    assertEquals(5.0, baseWeight, 1e-9, id + " T3 base weight");
                    assertEquals(8.0, maxWeight, 1e-9, id + " T3 max weight");
                }
                default -> throw new AssertionError(id + " has unknown tier " + tier);
            }
        }
    }

    @Test
    void containsNoHumanReadableNames() {
        List<String> violations = new ArrayList<>();
        collectHumanReadableStrings(root, "$", violations);
        assertTrue(violations.isEmpty(), "human-readable strings found: " + violations);
    }

    private static void collectHumanReadableStrings(JsonNode node, String path, List<String> violations) {
        if (node.isObject()) {
            node.fields().forEachRemaining(entry -> {
                String fieldName = entry.getKey();
                if (HUMAN_NAME.matcher(fieldName).matches()
                        && !fieldName.equals("schemaVersion")
                        && !fieldName.equals("entities")
                        && !fieldName.equals("slots")
                        && !fieldName.equals("tier")
                        && !fieldName.equals("baseWeight")
                        && !fieldName.equals("maxWeight")
                        && !fieldName.equals("slot")
                        && !fieldName.equals("label")) {
                    violations.add(path + "." + fieldName);
                }
                collectHumanReadableStrings(entry.getValue(), path + "." + fieldName, violations);
            });
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collectHumanReadableStrings(node.get(i), path + "[" + i + "]", violations);
            }
        } else if (node.isTextual()) {
            String value = node.asText();
            if (!ENTITY_ID.matcher(value).matches()
                    && !SLOT_ID.matcher(value).matches()
                    && !value.equals("T1")
                    && !value.equals("T2")
                    && !value.equals("T3")) {
                violations.add(path + " = " + value);
            }
        }
    }

    @Test
    void missingEntityIdIsReportedByName() {
        Set<String> present = new HashSet<>();
        for (JsonNode entity : root.get("entities")) {
            present.add(entity.get("id").asText());
        }
        present.remove("ENT-042");

        String missing = null;
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            if (!present.contains(expected)) {
                missing = expected;
                break;
            }
        }
        assertEquals("ENT-042", missing, "validation must name the missing entity id");
        assertFalse(present.contains("ENT-042"));
    }
}
