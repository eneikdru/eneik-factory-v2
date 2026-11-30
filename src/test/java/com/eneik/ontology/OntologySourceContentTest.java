package com.eneik.ontology;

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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Structural validation of the committed anonymised ontology source content.
 *
 * <p>Falsifiable checks: exactly 86 entity ids ENT-001..ENT-086, exactly 13 slot
 * ids SLOT-00..SLOT-12, every entity carries tier/baseWeight/maxWeight/slot, and
 * no entity carries a human-readable name field.
 */
class OntologySourceContentTest {

    private static final String RESOURCE = "/ontology/ontology-entities.json";
    private static final Set<String> ALLOWED_TIERS = Set.of("T1", "T2", "T3");

    private static JsonNode root;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(RESOURCE)) {
            assertNotNull(in, "ontology source content must be on the classpath at " + RESOURCE);
            root = new ObjectMapper().readTree(in);
        }
    }

    @Test
    void containsExactlyEightySixEntitiesWithContiguousIds() {
        JsonNode entities = root.get("entities");
        assertNotNull(entities, "entities array is required");
        assertEquals(86, entities.size(), "expected exactly 86 entity records");

        List<String> ids = new ArrayList<>();
        for (JsonNode entity : entities) {
            ids.add(entity.get("id").asText());
        }
        assertEquals(86, new HashSet<>(ids).size(), "entity ids must be unique");
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(ids.contains(expected), "missing entity id: " + expected);
        }
    }

    @Test
    void containsExactlyThirteenSlotsWithContiguousIds() {
        JsonNode slots = root.get("slots");
        assertNotNull(slots, "slots array is required");
        assertEquals(13, slots.size(), "expected exactly 13 slot records");

        Set<String> ids = new HashSet<>();
        for (JsonNode slot : slots) {
            ids.add(slot.get("id").asText());
        }
        assertEquals(13, ids.size(), "slot ids must be unique");
        for (int i = 0; i <= 12; i++) {
            String expected = String.format("SLOT-%02d", i);
            assertTrue(ids.contains(expected), "missing slot id: " + expected);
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

            JsonNode tier = entity.get("tier");
            assertNotNull(tier, id + " must carry a tier");
            assertTrue(ALLOWED_TIERS.contains(tier.asText()), id + " has unknown tier " + tier.asText());

            JsonNode baseWeight = entity.get("baseWeight");
            assertNotNull(baseWeight, id + " must carry a baseWeight");
            assertTrue(baseWeight.isNumber(), id + " baseWeight must be numeric");

            JsonNode maxWeight = entity.get("maxWeight");
            assertNotNull(maxWeight, id + " must carry a maxWeight");
            assertTrue(maxWeight.isNumber(), id + " maxWeight must be numeric");
            assertTrue(
                    maxWeight.asDouble() >= baseWeight.asDouble(),
                    id + " maxWeight must not be below baseWeight");

            JsonNode slot = entity.get("slot");
            assertNotNull(slot, id + " must carry a slot reference");
            assertTrue(slotIds.contains(slot.asText()), id + " references unknown slot " + slot.asText());
        }
    }

    @Test
    void noEntityCarriesAHumanReadableName() {
        for (JsonNode entity : root.get("entities")) {
            String id = entity.get("id").asText();
            assertFalse(entity.has("name"), id + " must not carry a human-readable name");
            assertFalse(entity.has("realName"), id + " must not carry a human-readable name");
            assertFalse(entity.has("label"), id + " must not carry a human-readable label");
        }
    }
}
