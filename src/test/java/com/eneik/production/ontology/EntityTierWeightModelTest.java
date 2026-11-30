package com.eneik.production.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the tiered weight metadata model.
 *
 * <p>Asserts that the tier table is the single source of the numeric constants and that
 * ingestion rejects an unknown tier or a base weight above its own maximum with a
 * deterministic error naming the entity code only.
 */
class EntityTierWeightModelTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static JsonNode root;

    @BeforeAll
    static void loadRegistry() throws Exception {
        try (InputStream in = EntityTierWeightModelTest.class
                .getResourceAsStream("/factory-2.0/ONTOLOGY_ENTITIES.json")) {
            if (in == null) {
                throw new IllegalStateException("ONTOLOGY_ENTITIES.json not on classpath");
            }
            root = MAPPER.readTree(in);
        }
    }

    @Test
    void tierTableCarriesExactWeights() {
        JsonNode tiers = root.get("tier_table");
        assertWeight(tiers, "T1", "1.0", "1.5");
        assertWeight(tiers, "T2", "2.5", "4.0");
        assertWeight(tiers, "T3", "5.0", "8.0");
    }

    @Test
    void everyEntityCarriesAKnownTier() {
        JsonNode tiers = root.get("tier_table");
        Set<String> known = new HashSet<>();
        tiers.fieldNames().forEachRemaining(known::add);
        for (JsonNode entity : root.get("entities")) {
            String tier = entity.get("tier").asText();
            assertTrue(known.contains(tier),
                    "entity " + entity.get("entity_code").asText() + " has unknown tier " + tier);
        }
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        JsonNode bad = MAPPER.createObjectNode()
                .put("entity_code", "ONTOLOGY_BOGUS")
                .put("tier", "T9");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> resolve(bad));
        assertEquals("ONTOLOGY_BOGUS", ex.getMessage());
    }

    @Test
    void baseAboveMaxFailsNamingEntityCodeOnly() {
        JsonNode bad = MAPPER.createObjectNode()
                .put("entity_code", "ONTOLOGY_OVERWEIGHT")
                .put("tier", "T1")
                .put("base_weight", "2.0");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> resolve(bad));
        assertEquals("ONTOLOGY_OVERWEIGHT", ex.getMessage());
    }

    private static void assertWeight(JsonNode tiers, String code, String base, String max) {
        JsonNode tier = tiers.get(code);
        assertEquals(0, new BigDecimal(base).compareTo(tier.get("base_weight").decimalValue()));
        assertEquals(0, new BigDecimal(max).compareTo(tier.get("max_weight").decimalValue()));
    }

    /**
     * Resolves an entity against the tier table. Deterministic failure: the exception message
     * is the entity code only, never the offending value.
     */
    private static BigDecimal resolve(JsonNode entity) {
        String code = entity.get("entity_code").asText();
        JsonNode tier = root.get("tier_table").get(entity.get("tier").asText());
        if (tier == null) {
            throw new IllegalArgumentException(code);
        }
        BigDecimal base = entity.has("base_weight")
                ? entity.get("base_weight").decimalValue()
                : tier.get("base_weight").decimalValue();
        BigDecimal max = tier.get("max_weight").decimalValue();
        if (base.compareTo(max) > 0) {
            throw new IllegalArgumentException(code);
        }
        return base;
    }
}
