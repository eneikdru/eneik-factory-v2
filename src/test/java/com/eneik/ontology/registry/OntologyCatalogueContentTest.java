package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Verifies the committed anonymised ontology catalogue content.
 *
 * Acceptance criteria covered:
 *  - exactly 86 entity records with ids ENT-001..ENT-086 (no duplicates, no gaps)
 *  - exactly 13 slot records SLOT-00..SLOT-12 (no duplicates, no gaps)
 *  - every entity carries tier (T1/T2/T3), baseWeight, maxWeight and a slot reference
 *  - no entity carries a human-readable real name
 *  - no string value hashes to a known blocked digest
 */
class OntologyCatalogueContentTest {

    private static final String CATALOGUE_RESOURCE = "/ontology/ONTOLOGY_ENTITIES.json";
    private static final String BLOCKED_HASHES_RESOURCE = "/ontology/blocked_hashes.json";

    private static final int EXPECTED_ENTITY_COUNT = 86;
    private static final int EXPECTED_SLOT_COUNT = 13;

    private static final Pattern ENTITY_ID_PATTERN = Pattern.compile("^ENT-(\\d{3})$");
    private static final Pattern SLOT_ID_PATTERN = Pattern.compile("^SLOT-(\\d{2})$");

    private static JsonNode catalogue;
    private static JsonNode blockedHashes;

    @BeforeAll
    static void loadResources() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = OntologyCatalogueContentTest.class.getResourceAsStream(CATALOGUE_RESOURCE)) {
            assertNotNull(in, "Missing ontology catalogue resource: " + CATALOGUE_RESOURCE);
            catalogue = mapper.readTree(in);
        }
        try (InputStream in = OntologyCatalogueContentTest.class.getResourceAsStream(BLOCKED_HASHES_RESOURCE)) {
            assertNotNull(in, "Missing blocked hashes resource: " + BLOCKED_HASHES_RESOURCE);
            blockedHashes = mapper.readTree(in);
        }
    }

    @Test
    void catalogueContainsExactly86EntitiesWithContiguousIds() {
        JsonNode entities = catalogue.get("entities");
        assertNotNull(entities, "Catalogue must contain an 'entities' array");
        assertTrue(entities.isArray(), "'entities' must be an array");
        assertEquals(EXPECTED_ENTITY_COUNT, entities.size(),
                "Expected exactly " + EXPECTED_ENTITY_COUNT + " entity records");

        Set<String> seen = new HashSet<>();
        for (JsonNode entity : entities) {
            String id = entity.path("id").asText(null);
            assertNotNull(id, "Every entity must have an 'id'");
            assertTrue(ENTITY_ID_PATTERN.matcher(id).matches(),
                    "Entity id must match ENT-NNN, got: " + id);
            assertTrue(seen.add(id), "Duplicate entity id: " + id);
        }

        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(seen.contains(expected), "Missing entity id: " + expected);
        }
    }

    @Test
    void catalogueContainsExactly13SlotsWithContiguousIds() {
        JsonNode slots = catalogue.get("slots");
        assertNotNull(slots, "Catalogue must contain a 'slots' array");
        assertTrue(slots.isArray(), "'slots' must be an array");
        assertEquals(EXPECTED_SLOT_COUNT, slots.size(),
                "Expected exactly " + EXPECTED_SLOT_COUNT + " slot records");

        Set<String> seen = new HashSet<>();
        for (JsonNode slot : slots) {
            String id = slot.path("id").asText(null);
            assertNotNull(id, "Every slot must have an 'id'");
            assertTrue(SLOT_ID_PATTERN.matcher(id).matches(),
                    "Slot id must match SLOT-NN, got: " + id);
            assertTrue(seen.add(id), "Duplicate slot id: " + id);
        }

        for (int i = 0; i <= 12; i++) {
            String expected = String.format("SLOT-%02d", i);
            assertTrue(seen.contains(expected), "Missing slot id: " + expected);
        }
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() {
        JsonNode entities = catalogue.get("entities");
        Set<String> slotIds = new HashSet<>();
        for (JsonNode slot : catalogue.get("slots")) {
            slotIds.add(slot.path("id").asText());
        }

        for (JsonNode entity : entities) {
            String id = entity.path("id").asText();

            String tier = entity.path("tier").asText(null);
            assertNotNull(tier, "Entity " + id + " must carry a 'tier'");
            assertTrue(tier.equals("T1") || tier.equals("T2") || tier.equals("T3"),
                    "Entity " + id + " has invalid tier: " + tier);

            assertTrue(entity.hasNonNull("baseWeight"),
                    "Entity " + id + " must carry a 'baseWeight'");
            assertTrue(entity.path("baseWeight").isNumber(),
                    "Entity " + id + " baseWeight must be numeric");

            assertTrue(entity.hasNonNull("maxWeight"),
                    "Entity " + id + " must carry a 'maxWeight'");
            assertTrue(entity.path("maxWeight").isNumber(),
                    "Entity " + id + " maxWeight must be numeric");

            String slotRef = entity.path("slot").asText(null);
            assertNotNull(slotRef, "Entity " + id + " must carry a 'slot' reference");
            assertTrue(slotIds.contains(slotRef),
                    "Entity " + id + " references unknown slot: " + slotRef);
        }
    }

    @Test
    void noEntityCarriesAHumanReadableRealName() {
        JsonNode entities = catalogue.get("entities");
        for (JsonNode entity : entities) {
            String id = entity.path("id").asText();
            assertFalse(entity.has("name"),
                    "Entity " + id + " must not carry a 'name' field");
            assertFalse(entity.has("realName"),
                    "Entity " + id + " must not carry a 'realName' field");
            assertFalse(entity.has("label"),
                    "Entity " + id + " must not carry a 'label' field");
        }
    }

    @Test
    void noStringValueMatchesAKnownBlockedDigest() throws NoSuchAlgorithmException {
        Set<String> blocked = new HashSet<>();
        JsonNode hashes = blockedHashes;
        if (hashes.isArray()) {
            for (JsonNode h : hashes) {
                blocked.add(h.asText());
            }
        } else if (hashes.has("hashes") && hashes.get("hashes").isArray()) {
            for (JsonNode h : hashes.get("hashes")) {
                blocked.add(h.asText());
            }
        }

        List<String> strings = new ArrayList<>();
        collectStrings(catalogue, strings);

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String value : strings) {
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            String hexValue = hex.toString();
            assertFalse(blocked.contains(hexValue),
                    "Catalogue string value matches a blocked digest");
        }
    }

    private static void collectStrings(JsonNode node, List<String> out) {
        if (node == null) {
            return;
        }
        if (node.isTextual()) {
            out.add(node.asText());
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collectStrings(child, out);
            }
        } else if (node.isObject()) {
            node.fields().forEachRemaining(entry -> collectStrings(entry.getValue(), out));
        }
    }
}
