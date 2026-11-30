package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies the committed anonymised ontology source content: exact entity and slot
 * coverage, mandatory tier/weight/slot fields, absence of human-readable names, and
 * zero matches against the blocked digest set.
 */
class OntologySourceContentTest {

    private static final String ONTOLOGY_RESOURCE = "/ontology/ONTOLOGY_ENTITIES.json";
    private static final String BLOCKED_HASHES_RESOURCE = "/ontology/blocked_hashes.json";
    private static final Pattern ENTITY_ID = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_ID = Pattern.compile("SLOT-\\d{2}");
    private static final Set<String> ALLOWED_TIERS = Set.of("T1", "T2", "T3");

    private static JsonNode ontology;
    private static Set<String> blockedHashes;

    @BeforeAll
    static void load() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(ONTOLOGY_RESOURCE)) {
            assertNotNull(in, "ontology resource must exist: " + ONTOLOGY_RESOURCE);
            ontology = mapper.readTree(in);
        }
        blockedHashes = loadBlockedHashes(mapper);
    }

    private static Set<String> loadBlockedHashes(ObjectMapper mapper) throws IOException {
        Set<String> hashes = new HashSet<>();
        try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(BLOCKED_HASHES_RESOURCE)) {
            if (in == null) {
                return hashes;
            }
            JsonNode root = mapper.readTree(in);
            collectHashes(root, hashes);
        }
        return hashes;
    }

    private static void collectHashes(JsonNode node, Set<String> sink) {
        if (node == null) {
            return;
        }
        if (node.isTextual()) {
            String value = node.asText();
            if (value.matches("[0-9a-fA-F]{64}")) {
                sink.add(value.toLowerCase());
            }
            return;
        }
        if (node.isArray() || node.isObject()) {
            for (Iterator<JsonNode> it = node.elements(); it.hasNext(); ) {
                collectHashes(it.next(), sink);
            }
        }
    }

    @Test
    void containsExactly86EntitiesWithContiguousIds() {
        JsonNode entities = ontology.get("entities");
        assertNotNull(entities, "entities array must be present");
        assertTrue(entities.isArray(), "entities must be an array");
        assertEquals(86, entities.size(), "must contain exactly 86 entity records");

        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode entity : entities) {
            String id = entity.path("id").asText();
            assertTrue(ENTITY_ID.matcher(id).matches(), "entity id must match ENT-NNN: " + id);
            assertTrue(seen.add(id), "duplicate entity id: " + id);
        }
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(seen.contains(expected), "missing entity id: " + expected);
        }
    }

    @Test
    void containsExactly13SlotsWithContiguousIds() {
        JsonNode slots = ontology.get("slots");
        assertNotNull(slots, "slots array must be present");
        assertTrue(slots.isArray(), "slots must be an array");
        assertEquals(13, slots.size(), "must contain exactly 13 slot records");

        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode slot : slots) {
            String id = slot.path("id").asText();
            assertTrue(SLOT_ID.matcher(id).matches(), "slot id must match SLOT-NN: " + id);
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
        for (JsonNode slot : ontology.get("slots")) {
            slotIds.add(slot.path("id").asText());
        }

        for (JsonNode entity : ontology.get("entities")) {
            String id = entity.path("id").asText();
            String tier = entity.path("tier").asText();
            assertTrue(ALLOWED_TIERS.contains(tier), id + " has invalid tier: " + tier);

            assertTrue(entity.hasNonNull("baseWeight"), id + " must carry baseWeight");
            assertTrue(entity.hasNonNull("maxWeight"), id + " must carry maxWeight");
            double base = entity.get("baseWeight").asDouble();
            double max = entity.get("maxWeight").asDouble();
            assertTrue(base > 0.0, id + " baseWeight must be positive");
            assertTrue(max >= base, id + " maxWeight must be >= baseWeight");

            String slot = entity.path("slot").asText();
            assertTrue(slotIds.contains(slot), id + " references unknown slot: " + slot);
        }
    }

    @Test
    void tierWeightCeilingsMatchTheThreeTierModel() {
        for (JsonNode entity : ontology.get("entities")) {
            String id = entity.path("id").asText();
            String tier = entity.path("tier").asText();
            double base = entity.get("baseWeight").asDouble();
            double max = entity.get("maxWeight").asDouble();
            switch (tier) {
                case "T1" -> {
                    assertEquals(1.0, base, 1e-9, id + " T1 base weight must be 1.0");
                    assertEquals(1.5, max, 1e-9, id + " T1 max weight must be 1.5");
                }
                case "T2" -> {
                    assertEquals(2.5, base, 1e-9, id + " T2 base weight must be 2.5");
                    assertEquals(4.0, max, 1e-9, id + " T2 max weight must be 4.0");
                }
                case "T3" -> {
                    assertEquals(5.0, base, 1e-9, id + " T3 base weight must be 5.0");
                    assertEquals(8.0, max, 1e-9, id + " T3 max weight must be 8.0");
                }
                default -> throw new AssertionError(id + " has invalid tier: " + tier);
            }
        }
    }

    @Test
    void noHumanReadableNamesArePresent() {
        List<String> stringValues = new ArrayList<>();
        collectStrings(ontology, stringValues);
        for (String value : stringValues) {
            assertTrue(
                    value.matches("ENT-\\d{3}|SLOT-\\d{2}|T[123]|\\d+(\\.\\d+)?"),
                    "unexpected human-readable string value in ontology source: " + value);
        }
    }

    @Test
    void noStringValueMatchesTheBlockedDigestSet() {
        List<String> stringValues = new ArrayList<>();
        collectStrings(ontology, stringValues);
        for (String value : stringValues) {
            String digest = sha256Hex(value);
            assertFalse(
                    blockedHashes.contains(digest),
                    "string value matches a blocked digest (leak): " + value);
        }
    }

    private static void collectStrings(JsonNode node, List<String> sink) {
        if (node == null) {
            return;
        }
        if (node.isTextual()) {
            sink.add(node.asText());
            return;
        }
        if (node.isArray() || node.isObject()) {
            for (Iterator<JsonNode> it = node.elements(); it.hasNext(); ) {
                collectStrings(it.next(), sink);
            }
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
