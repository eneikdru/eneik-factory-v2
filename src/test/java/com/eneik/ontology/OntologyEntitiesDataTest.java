package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused validation of the committed anonymised ontology source content.
 *
 * <p>Asserts the acceptance criteria for the data artifact: exactly 86 entity
 * records ENT-001..ENT-086, exactly 13 slot records SLOT-00..SLOT-12, no
 * duplicate or missing identifiers, every entity carrying tier/baseWeight/
 * maxWeight/slotRef, and zero matches against the blocked digest set.</p>
 */
class OntologyEntitiesDataTest {

    private static final String ONTOLOGY_PATH = "/ontology/ONTOLOGY_ENTITIES.json";
    private static final String BLOCKED_HASHES_PATH = "/ontology/blocked_hashes.json";

    private static JsonNode root;
    private static ObjectMapper mapper;

    @BeforeAll
    static void load() throws Exception {
        mapper = new ObjectMapper();
        try (InputStream in = OntologyEntitiesDataTest.class.getResourceAsStream(ONTOLOGY_PATH)) {
            assertNotNull(in, "ontology resource must exist on the classpath: " + ONTOLOGY_PATH);
            root = mapper.readTree(in);
        }
    }

    @Test
    void containsExactly86EntitiesWithSequentialIds() {
        JsonNode entities = root.get("entities");
        assertNotNull(entities, "entities array must be present");
        assertTrue(entities.isArray(), "entities must be an array");
        assertEquals(86, entities.size(), "must contain exactly 86 entity records");

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 86; i++) {
            String expected = String.format("ENT-%03d", i + 1);
            String actual = entities.get(i).get("id").asText();
            assertEquals(expected, actual, "entity at index " + i + " must have id " + expected);
            assertTrue(seen.add(actual), "duplicate entity id: " + actual);
        }
    }

    @Test
    void containsExactly13SlotsWithSequentialIds() {
        JsonNode slots = root.get("slots");
        assertNotNull(slots, "slots array must be present");
        assertTrue(slots.isArray(), "slots must be an array");
        assertEquals(13, slots.size(), "must contain exactly 13 slot records");

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 13; i++) {
            String expected = String.format("SLOT-%02d", i);
            String actual = slots.get(i).get("id").asText();
            assertEquals(expected, actual, "slot at index " + i + " must have id " + expected);
            assertTrue(seen.add(actual), "duplicate slot id: " + actual);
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
            assertTrue(entity.hasNonNull("tier"), id + " must carry a tier");
            assertTrue(entity.hasNonNull("baseWeight"), id + " must carry a baseWeight");
            assertTrue(entity.hasNonNull("maxWeight"), id + " must carry a maxWeight");
            assertTrue(entity.hasNonNull("slotRef"), id + " must carry a slotRef");

            String tier = entity.get("tier").asText();
            double base = entity.get("baseWeight").asDouble();
            double max = entity.get("maxWeight").asDouble();
            String slotRef = entity.get("slotRef").asText();

            assertTrue(slotIds.contains(slotRef), id + " references unknown slot " + slotRef);
            assertTrue(base <= max, id + " baseWeight must not exceed maxWeight");

            switch (tier) {
                case "T1" -> {
                    assertEquals(1.0, base, 1e-9, id + " T1 baseWeight must be 1.0");
                    assertEquals(1.5, max, 1e-9, id + " T1 maxWeight must be 1.5");
                }
                case "T2" -> {
                    assertEquals(2.5, base, 1e-9, id + " T2 baseWeight must be 2.5");
                    assertEquals(4.0, max, 1e-9, id + " T2 maxWeight must be 4.0");
                }
                case "T3" -> {
                    assertEquals(5.0, base, 1e-9, id + " T3 baseWeight must be 5.0");
                    assertEquals(8.0, max, 1e-9, id + " T3 maxWeight must be 8.0");
                }
                default -> throw new AssertionError(id + " has unknown tier " + tier);
            }
        }
    }

    @Test
    void noStringValueMatchesBlockedDigestSet() throws Exception {
        Set<String> blocked = loadBlockedHashes();
        List<String> strings = new ArrayList<>();
        collectStrings(root, strings);

        for (String value : strings) {
            String digest = sha256Hex(value);
            assertFalse(blocked.contains(digest),
                    "string value matches a blocked digest (leak): " + digest);
        }
    }

    @Test
    void missingEntityIdIsDetectable() {
        // Simulate a malformed file with ENT-042 removed and assert the validator
        // reports the missing id by name.
        List<String> ids = new ArrayList<>();
        for (JsonNode entity : root.get("entities")) {
            String id = entity.get("id").asText();
            if (!"ENT-042".equals(id)) {
                ids.add(id);
            }
        }
        String error = validateSequential(ids, "ENT", 86);
        assertNotNull(error, "validation must fail when an entity id is missing");
        assertTrue(error.contains("ENT-042"), "error must name the missing id, got: " + error);
    }

    private static String validateSequential(List<String> ids, String prefix, int expectedCount) {
        Set<String> present = new HashSet<>(ids);
        for (int i = 1; i <= expectedCount; i++) {
            String expected = String.format("%s-%03d", prefix, i);
            if (!present.contains(expected)) {
                return "missing identifier: " + expected;
            }
        }
        if (ids.size() != expectedCount) {
            return "expected " + expectedCount + " identifiers but found " + ids.size();
        }
        return null;
    }

    private static Set<String> loadBlockedHashes() throws Exception {
        Set<String> blocked = new HashSet<>();
        try (InputStream in = OntologyEntitiesDataTest.class.getResourceAsStream(BLOCKED_HASHES_PATH)) {
            if (in == null) {
                return blocked;
            }
            JsonNode node = mapper.readTree(in);
            if (node.isArray()) {
                for (JsonNode entry : node) {
                    blocked.add(entry.asText());
                }
            } else if (node.has("hashes") && node.get("hashes").isArray()) {
                for (JsonNode entry : node.get("hashes")) {
                    blocked.add(entry.asText());
                }
            }
        }
        return blocked;
    }

    private static void collectStrings(JsonNode node, List<String> out) {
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

    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
