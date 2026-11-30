package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused validation of the committed anonymised ontology source content.
 *
 * <p>Asserts the acceptance criteria: exactly 86 entities ENT-001..ENT-086, exactly 13 slots
 * SLOT-00..SLOT-12, no duplicate or missing identifiers, every entity carrying tier, base weight,
 * max weight and slot reference, tier weight ceilings respected, and zero matches against the
 * blocked digest set.
 */
class OntologySourceContentTest {

    private static final String ONTOLOGY_PATH = "/ontology/ontology-entities.json";
    private static final String BLOCKED_HASHES_PATH = "/ontology/blocked_hashes.json";

    private static final int EXPECTED_ENTITY_COUNT = 86;
    private static final int EXPECTED_SLOT_COUNT = 13;

    private static JsonNode root;

    @BeforeAll
    static void load() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(ONTOLOGY_PATH)) {
            assertNotNull(in, "ontology source content must be on the classpath at " + ONTOLOGY_PATH);
            root = mapper.readTree(in);
        }
    }

    @Test
    void containsExactly86EntitiesWithContiguousIds() {
        JsonNode entities = root.get("entities");
        assertNotNull(entities, "entities array is required");
        assertTrue(entities.isArray(), "entities must be an array");
        assertEquals(EXPECTED_ENTITY_COUNT, entities.size(), "entity count must be exactly 86");

        Set<String> seen = new HashSet<>();
        for (JsonNode entity : entities) {
            String id = entity.path("id").asText(null);
            assertNotNull(id, "every entity must carry an id");
            assertTrue(seen.add(id), "duplicate entity id: " + id);
        }

        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(seen.contains(expected), "missing entity id: " + expected);
        }
    }

    @Test
    void containsExactly13SlotsWithContiguousIds() {
        JsonNode slots = root.get("slots");
        assertNotNull(slots, "slots array is required");
        assertTrue(slots.isArray(), "slots must be an array");
        assertEquals(EXPECTED_SLOT_COUNT, slots.size(), "slot count must be exactly 13");

        Set<String> seen = new HashSet<>();
        for (JsonNode slot : slots) {
            String id = slot.path("id").asText(null);
            assertNotNull(id, "every slot must carry an id");
            assertTrue(seen.add(id), "duplicate slot id: " + id);
        }

        for (int i = 0; i < EXPECTED_SLOT_COUNT; i++) {
            String expected = String.format("SLOT-%02d", i);
            assertTrue(seen.contains(expected), "missing slot id: " + expected);
        }
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() {
        Set<String> slotIds = new HashSet<>();
        for (JsonNode slot : root.get("slots")) {
            slotIds.add(slot.path("id").asText());
        }

        for (JsonNode entity : root.get("entities")) {
            String id = entity.path("id").asText();
            String tier = entity.path("tier").asText(null);
            assertNotNull(tier, id + " must carry a tier");
            assertTrue(Set.of("T1", "T2", "T3").contains(tier), id + " has unknown tier " + tier);

            assertTrue(entity.has("baseWeight"), id + " must carry baseWeight");
            assertTrue(entity.has("maxWeight"), id + " must carry maxWeight");
            double base = entity.get("baseWeight").asDouble();
            double max = entity.get("maxWeight").asDouble();
            assertTrue(base > 0.0, id + " baseWeight must be positive");
            assertTrue(max >= base, id + " maxWeight must be >= baseWeight");

            String slot = entity.path("slot").asText(null);
            assertNotNull(slot, id + " must carry a slot reference");
            assertTrue(slotIds.contains(slot), id + " references unknown slot " + slot);

            assertTierCeiling(id, tier, base, max);
        }
    }

    private static void assertTierCeiling(String id, String tier, double base, double max) {
        switch (tier) {
            case "T1" -> {
                assertEquals(1.0, base, 1e-9, id + " T1 baseWeight must be 1.0");
                assertTrue(max <= 1.5 + 1e-9, id + " T1 maxWeight must not exceed 1.5");
            }
            case "T2" -> {
                assertEquals(2.5, base, 1e-9, id + " T2 baseWeight must be 2.5");
                assertTrue(max <= 4.0 + 1e-9, id + " T2 maxWeight must not exceed 4.0");
            }
            case "T3" -> {
                assertEquals(5.0, base, 1e-9, id + " T3 baseWeight must be 5.0");
                assertTrue(max <= 8.0 + 1e-9, id + " T3 maxWeight must not exceed 8.0");
            }
            default -> fail(id + " has unknown tier " + tier);
        }
    }

    @Test
    void noStringValueMatchesBlockedDigestSet() throws IOException, NoSuchAlgorithmException {
        Set<String> blocked = loadBlockedDigests();
        List<String> strings = new ArrayList<>();
        collectStrings(root, strings);

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String value : strings) {
            String hex = toHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
            assertFalse(blocked.contains(hex), "blocked digest match for a string value in ontology content");
        }
    }

    private static Set<String> loadBlockedDigests() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(BLOCKED_HASHES_PATH)) {
            if (in == null) {
                return Set.of();
            }
            JsonNode node = mapper.readTree(in);
            Set<String> digests = new HashSet<>();
            if (node.isArray()) {
                for (JsonNode entry : node) {
                    digests.add(entry.asText().toLowerCase());
                }
            } else if (node.isObject()) {
                Iterator<String> names = node.fieldNames();
                while (names.hasNext()) {
                    String name = names.next();
                    JsonNode value = node.get(name);
                    if (value.isTextual()) {
                        digests.add(value.asText().toLowerCase());
                    }
                }
            }
            return digests;
        }
    }

    private static void collectStrings(JsonNode node, List<String> out) {
        if (node.isTextual()) {
            out.add(node.asText());
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collectStrings(child, out);
            }
        } else if (node.isObject()) {
            Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                collectStrings(node.get(names.next()), out);
            }
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
