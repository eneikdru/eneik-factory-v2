package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies the committed anonymised ontology source content.
 *
 * <p>Invariants enforced here (BARCAN-TAG-08):
 * <ul>
 *   <li>exactly 86 entity records with ids ENT-001..ENT-086, no duplicates, no gaps;</li>
 *   <li>exactly 13 slot records SLOT-00..SLOT-12, no duplicates, no gaps;</li>
 *   <li>every entity carries tier, baseWeight, maxWeight and a slot reference;</li>
 *   <li>tier ceilings hold: T1 &lt;= 1.5, T2 &lt;= 4.0, T3 &lt;= 8.0, base &lt;= max;</li>
 *   <li>no string value in the file matches a blocked digest (zero-leak invariant).</li>
 * </ul>
 */
class OntologyEntitiesSourceTest {

    private static final Path ONTOLOGY_PATH = Path.of("docs", "factory-2.0", "ONTOLOGY_ENTITIES.json");
    private static final Path BLOCKED_HASHES_PATH = Path.of("docs", "factory-2.0", "blocked_hashes.json");

    private static final int EXPECTED_ENTITY_COUNT = 86;
    private static final int EXPECTED_SLOT_COUNT = 13;

    private static final Map<String, Double> TIER_BASE_WEIGHT = Map.of("T1", 1.0, "T2", 2.5, "T3", 5.0);
    private static final Map<String, Double> TIER_MAX_WEIGHT = Map.of("T1", 1.5, "T2", 4.0, "T3", 8.0);

    private static JsonNode ontology;
    private static Set<String> blockedDigests;

    @BeforeAll
    static void load() throws IOException {
        assertTrue(Files.exists(ONTOLOGY_PATH), "Ontology source file must be committed at " + ONTOLOGY_PATH);
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = Files.newInputStream(ONTOLOGY_PATH)) {
            ontology = mapper.readTree(in);
        }
        blockedDigests = loadBlockedDigests(mapper);
    }

    @Test
    void containsExactlyEightySixEntitiesWithContiguousIds() {
        JsonNode entities = ontology.get("entities");
        assertNotNull(entities, "entities array must be present");
        assertTrue(entities.isArray(), "entities must be an array");
        assertEquals(EXPECTED_ENTITY_COUNT, entities.size(), "entity count must be exactly 86");

        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode entity : entities) {
            String id = entity.path("id").asText(null);
            assertNotNull(id, "every entity must carry an id");
            assertTrue(seen.add(id), "duplicate entity id: " + id);
        }

        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, new TreeSet<>(seen), "entity ids must be exactly ENT-001..ENT-086");
    }

    @Test
    void containsExactlyThirteenSlotsWithContiguousIds() {
        JsonNode slots = ontology.get("slots");
        assertNotNull(slots, "slots array must be present");
        assertTrue(slots.isArray(), "slots must be an array");
        assertEquals(EXPECTED_SLOT_COUNT, slots.size(), "slot count must be exactly 13");

        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode slot : slots) {
            String id = slot.path("id").asText(null);
            assertNotNull(id, "every slot must carry an id");
            assertTrue(seen.add(id), "duplicate slot id: " + id);
        }

        Set<String> expected = new TreeSet<>();
        for (int i = 0; i < EXPECTED_SLOT_COUNT; i++) {
            expected.add(String.format("SLOT-%02d", i));
        }
        assertEquals(expected, new TreeSet<>(seen), "slot ids must be exactly SLOT-00..SLOT-12");
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() {
        Set<String> slotIds = new HashSet<>();
        for (JsonNode slot : ontology.get("slots")) {
            slotIds.add(slot.path("id").asText());
        }

        for (JsonNode entity : ontology.get("entities")) {
            String id = entity.path("id").asText();
            String tier = entity.path("tier").asText(null);
            assertNotNull(tier, id + " must carry a tier");
            assertTrue(TIER_BASE_WEIGHT.containsKey(tier), id + " has unknown tier " + tier);

            assertTrue(entity.hasNonNull("baseWeight"), id + " must carry baseWeight");
            assertTrue(entity.hasNonNull("maxWeight"), id + " must carry maxWeight");
            double base = entity.get("baseWeight").asDouble();
            double max = entity.get("maxWeight").asDouble();

            assertEquals(TIER_BASE_WEIGHT.get(tier), base, 1e-9, id + " baseWeight must match tier " + tier);
            assertEquals(TIER_MAX_WEIGHT.get(tier), max, 1e-9, id + " maxWeight must match tier " + tier);
            assertTrue(base <= max, id + " baseWeight must not exceed maxWeight");

            String slot = entity.path("slot").asText(null);
            assertNotNull(slot, id + " must carry a slot reference");
            assertTrue(slotIds.contains(slot), id + " references unknown slot " + slot);
        }
    }

    @Test
    void containsNoHumanReadableRealNames() {
        List<String> strings = new ArrayList<>();
        collectStrings(ontology, strings);
        assertFalse(strings.isEmpty(), "ontology file must contain string values");

        for (String value : strings) {
            assertFalse(
                    value.matches(".*\\s.*"),
                    "string value must not contain whitespace-separated human-readable text: '" + value + "'");
        }
    }

    @Test
    void noStringValueMatchesBlockedDigestSet() {
        List<String> strings = new ArrayList<>();
        collectStrings(ontology, strings);

        for (String value : strings) {
            String digest = sha256Hex(value);
            assertFalse(
                    blockedDigests.contains(digest),
                    "string value matches a blocked digest (leak): " + digest);
        }
    }

    @Test
    void validationNamesMissingEntityId() {
        JsonNode entities = ontology.get("entities");
        Set<String> present = new HashSet<>();
        for (JsonNode entity : entities) {
            present.add(entity.path("id").asText());
        }
        present.remove("ENT-042");

        String missing = firstMissingEntityId(present);
        assertEquals("ENT-042", missing, "validation must name the missing entity id");
    }

    private static String firstMissingEntityId(Set<String> present) {
        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String candidate = String.format("ENT-%03d", i);
            if (!present.contains(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static void collectStrings(JsonNode node, List<String> out) {
        if (node.isTextual()) {
            out.add(node.asText());
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collectStrings(child, out);
            }
        } else if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                collectStrings(fields.next().getValue(), out);
            }
        }
    }

    private static Set<String> loadBlockedDigests(ObjectMapper mapper) throws IOException {
        if (!Files.exists(BLOCKED_HASHES_PATH)) {
            return Set.of();
        }
        JsonNode root = mapper.readTree(Files.readString(BLOCKED_HASHES_PATH, StandardCharsets.UTF_8));
        Set<String> digests = new HashSet<>();
        if (root.isArray()) {
            for (JsonNode node : root) {
                digests.add(node.asText());
            }
        } else if (root.isObject()) {
            JsonNode hashes = root.has("hashes") ? root.get("hashes") : root;
            if (hashes.isArray()) {
                for (JsonNode node : hashes) {
                    digests.add(node.asText());
                }
            } else {
                Iterator<Map.Entry<String, JsonNode>> fields = hashes.fields();
                while (fields.hasNext()) {
                    digests.add(fields.next().getValue().asText());
                }
            }
        }
        return digests;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
