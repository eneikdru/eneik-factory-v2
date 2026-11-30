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
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the committed anonymised ontology source content.
 *
 * <p>Asserts the acceptance criteria for the ontology data slice: exactly 86
 * entity records ENT-001..ENT-086, exactly 13 slot records SLOT-00..SLOT-12,
 * no duplicates or gaps, every entity carrying tier/baseWeight/maxWeight/slot,
 * tier-consistent weight bounds, and no string value matching the blocked
 * digest set.</p>
 */
class OntologySourceContentTest {

    private static final String ONTOLOGY_RESOURCE = "/ontology/ontology-entities.json";
    private static final String BLOCKED_HASHES_RESOURCE = "/ontology/blocked_hashes.json";

    private static JsonNode root;
    private static ObjectMapper mapper;

    @BeforeAll
    static void load() throws Exception {
        mapper = new ObjectMapper();
        try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(ONTOLOGY_RESOURCE)) {
            assertNotNull(in, "ontology resource must exist on the classpath: " + ONTOLOGY_RESOURCE);
            root = mapper.readTree(in);
        }
    }

    @Test
    void containsExactly86EntitiesWithContiguousIds() {
        JsonNode entities = root.get("entities");
        assertNotNull(entities, "entities array must be present");
        assertTrue(entities.isArray(), "entities must be an array");
        assertEquals(86, entities.size(), "must contain exactly 86 entity records");

        Set<String> seen = new HashSet<>();
        for (JsonNode entity : entities) {
            String id = entity.get("id").asText();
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
        assertTrue(slots.isArray(), "slots must be an array");
        assertEquals(13, slots.size(), "must contain exactly 13 slot records");

        Set<String> seen = new HashSet<>();
        for (JsonNode slot : slots) {
            String id = slot.get("id").asText();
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
            assertTrue(entity.hasNonNull("tier"), id + " must carry a tier");
            assertTrue(entity.hasNonNull("baseWeight"), id + " must carry a baseWeight");
            assertTrue(entity.hasNonNull("maxWeight"), id + " must carry a maxWeight");
            assertTrue(entity.hasNonNull("slot"), id + " must carry a slot reference");

            String tier = entity.get("tier").asText();
            double base = entity.get("baseWeight").asDouble();
            double max = entity.get("maxWeight").asDouble();
            String slot = entity.get("slot").asText();

            assertTrue(slotIds.contains(slot), id + " references unknown slot " + slot);
            assertTrue(base > 0.0, id + " baseWeight must be positive");
            assertTrue(max >= base, id + " maxWeight must be >= baseWeight");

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
        Set<String> blocked = loadBlockedDigests();
        List<String> strings = new ArrayList<>();
        collectStrings(root, strings);

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String value : strings) {
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            String hex = toHex(hash);
            assertFalse(blocked.contains(hex), "blocked digest match for value: " + value);
        }
    }

    private static Set<String> loadBlockedDigests() throws Exception {
        Set<String> blocked = new HashSet<>();
        try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(BLOCKED_HASHES_RESOURCE)) {
            if (in == null) {
                return blocked;
            }
            JsonNode node = mapper.readTree(in);
            if (node.isArray()) {
                for (JsonNode entry : node) {
                    blocked.add(entry.asText());
                }
            } else if (node.isObject()) {
                Iterator<String> names = node.fieldNames();
                while (names.hasNext()) {
                    blocked.add(names.next());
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
            Iterator<JsonNode> children = node.elements();
            while (children.hasNext()) {
                collectStrings(children.next(), out);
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
