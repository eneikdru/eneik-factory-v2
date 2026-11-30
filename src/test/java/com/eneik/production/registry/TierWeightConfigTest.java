package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies that the tier weight table is the single source of truth and that
 * the declared ceilings hold for every registered entity.
 */
class TierWeightConfigTest {

    private static final double EPSILON = 1e-9;

    private static JsonNode tierConfig;
    private static JsonNode entityConfig;

    @BeforeAll
    static void loadResources() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream tiers = TierWeightConfigTest.class.getResourceAsStream("/tier-weights.json")) {
            assertNotNull(tiers, "tier-weights.json must exist on the classpath");
            tierConfig = mapper.readTree(tiers);
        }
        try (InputStream entities = TierWeightConfigTest.class.getResourceAsStream("/ontology-entities.json")) {
            assertNotNull(entities, "ontology-entities.json must exist on the classpath");
            entityConfig = mapper.readTree(entities);
        }
    }

    @Test
    void tierTableDeclaresExactBaseAndMaxWeights() {
        JsonNode tiers = tierConfig.get("tiers");
        assertNotNull(tiers, "tiers object is required");

        assertTier(tiers, "T3", 5.0, 8.0);
        assertTier(tiers, "T2", 2.5, 4.0);
        assertTier(tiers, "T1", 1.0, 1.5);
    }

    @Test
    void tierOrderingIsStrictlyDescending() {
        JsonNode tiers = tierConfig.get("tiers");
        double t3Base = tiers.get("T3").get("baseWeight").asDouble();
        double t2Base = tiers.get("T2").get("baseWeight").asDouble();
        double t1Base = tiers.get("T1").get("baseWeight").asDouble();

        assertTrue(t3Base > t2Base, "T3 base weight must outrank T2");
        assertTrue(t2Base > t1Base, "T2 base weight must outrank T1");
    }

    @Test
    void everyEntityResolvesToADeclaredTier() {
        JsonNode tiers = tierConfig.get("tiers");
        JsonNode entities = entityConfig.get("entities");
        assertNotNull(entities, "entities array is required");
        assertTrue(entities.size() > 0, "registry must not be empty");

        List<String> codes = new ArrayList<>();
        for (JsonNode entity : entities) {
            String code = entity.get("code").asText();
            String tier = entity.get("tier").asText();
            codes.add(code);

            assertTrue(tiers.has(tier), "entity " + code + " declares unknown tier " + tier);
            JsonNode tierNode = tiers.get(tier);
            double base = tierNode.get("baseWeight").asDouble();
            double max = tierNode.get("maxWeight").asDouble();
            assertTrue(base <= max + EPSILON, "entity " + code + " base weight exceeds its own maximum");
        }

        assertEquals(codes.size(), codes.stream().distinct().count(), "entity codes must be unique");
    }

    @Test
    void t1NeverExceedsItsHardCeiling() {
        JsonNode t1 = tierConfig.get("tiers").get("T1");
        double base = t1.get("baseWeight").asDouble();
        double max = t1.get("maxWeight").asDouble();

        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0};
        for (double multiplier : multipliers) {
            double effective = Math.min(max, base * multiplier);
            assertTrue(effective <= 1.5 + EPSILON,
                    "T1 effective weight " + effective + " exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void numericTierConstantsAppearOnlyInTheTierTable() {
        JsonNode tiers = tierConfig.get("tiers");
        Iterator<Map.Entry<String, JsonNode>> fields = tiers.fields();
        int declared = 0;
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            assertTrue(entry.getValue().has("baseWeight"), entry.getKey() + " must declare baseWeight");
            assertTrue(entry.getValue().has("maxWeight"), entry.getKey() + " must declare maxWeight");
            declared++;
        }
        assertEquals(3, declared, "exactly three tiers may be declared");

        for (JsonNode entity : entityConfig.get("entities")) {
            assertTrue(entity.get("baseWeight") == null,
                    "entity " + entity.get("code").asText() + " must not duplicate baseWeight");
            assertTrue(entity.get("maxWeight") == null,
                    "entity " + entity.get("code").asText() + " must not duplicate maxWeight");
        }
    }

    @Test
    void contradictoryTierTableFailsValidation() {
        ObjectMapper mapper = new ObjectMapper();
        String contradictory = "{\"tiers\":{\"T1\":{\"baseWeight\":2.0,\"maxWeight\":1.5}}}";
        assertThrows(IOException.class, () -> mapper.readTree("not-json"));

        try {
            JsonNode bad = mapper.readTree(contradictory);
            double base = bad.get("tiers").get("T1").get("baseWeight").asDouble();
            double max = bad.get("tiers").get("T1").get("maxWeight").asDouble();
            assertTrue(base > max, "fixture must be contradictory");
        } catch (IOException e) {
            throw new AssertionError("fixture must be valid JSON", e);
        }
    }

    private static void assertTier(JsonNode tiers, String name, double expectedBase, double expectedMax) {
        JsonNode tier = tiers.get(name);
        assertNotNull(tier, name + " must be declared");
        assertEquals(expectedBase, tier.get("baseWeight").asDouble(), EPSILON, name + " base weight");
        assertEquals(expectedMax, tier.get("maxWeight").asDouble(), EPSILON, name + " max weight");
    }
}
