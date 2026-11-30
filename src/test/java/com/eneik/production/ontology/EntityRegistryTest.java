package com.eneik.production.ontology;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityRegistryTest {

    private static final double EPSILON = 1e-9;

    private static EntityRegistry load(String json) {
        return EntityRegistry.load(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static final String VALID = "{\n"
            + "  \"tiers\": {\n"
            + "    \"T3\": { \"base_weight\": 5.0, \"max_weight\": 8.0 },\n"
            + "    \"T2\": { \"base_weight\": 2.5, \"max_weight\": 4.0 },\n"
            + "    \"T1\": { \"base_weight\": 1.0, \"max_weight\": 1.5 }\n"
            + "  },\n"
            + "  \"entities\": [\n"
            + "    { \"code\": \"FACTORY\", \"tier\": \"T3\" },\n"
            + "    { \"code\": \"WORKER\", \"tier\": \"T2\" },\n"
            + "    { \"code\": \"NOTE\", \"tier\": \"T1\" }\n"
            + "  ]\n"
            + "}\n";

    @Test
    void defaultResourceLoadsAndEveryEntityCarriesTierAndWeights() {
        EntityRegistry registry = EntityRegistry.loadDefault();
        assertEquals(3, registry.tiers().size());
        assertTrue(registry.entities().size() > 0);
        for (RegisteredEntity entity : registry.entities().values()) {
            assertTrue(entity.tier().equals("T1") || entity.tier().equals("T2") || entity.tier().equals("T3"));
            assertTrue(entity.baseWeight() > 0.0);
            assertTrue(entity.maxWeight() >= entity.baseWeight());
        }
    }

    @Test
    void tierTableMatchesCanonicalValues() {
        EntityRegistry registry = load(VALID);
        assertEquals(5.0, registry.tiers().get("T3").baseWeight(), EPSILON);
        assertEquals(8.0, registry.tiers().get("T3").maxWeight(), EPSILON);
        assertEquals(2.5, registry.tiers().get("T2").baseWeight(), EPSILON);
        assertEquals(4.0, registry.tiers().get("T2").maxWeight(), EPSILON);
        assertEquals(1.0, registry.tiers().get("T1").baseWeight(), EPSILON);
        assertEquals(1.5, registry.tiers().get("T1").maxWeight(), EPSILON);
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        EntityRegistry registry = load(VALID);
        RegisteredEntity note = registry.entity("NOTE");
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0, 1000.0, Double.MAX_VALUE};
        for (double multiplier : multipliers) {
            assertTrue(note.effectiveWeight(multiplier) <= 1.5 + EPSILON,
                    "T1 exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingIsAStoredFact() {
        EntityRegistry registry = load(VALID);
        double multiplier = 1000.0;
        double t3 = registry.entity("FACTORY").effectiveWeight(multiplier);
        double t2 = registry.entity("WORKER").effectiveWeight(multiplier);
        double t1 = registry.entity("NOTE").effectiveWeight(multiplier);
        assertTrue(t3 > t2);
        assertTrue(t2 > t1);
    }

    @Test
    void contradictingTierTableFailsValidation() {
        String bad = VALID.replace("\"base_weight\": 1.0, \"max_weight\": 1.5",
                "\"base_weight\": 1.0, \"max_weight\": 9.0");
        OntologyConfigException error = assertThrows(OntologyConfigException.class, () -> load(bad));
        assertTrue(error.getMessage().contains("T1"));
    }

    @Test
    void unknownTierFailsWithDeterministicErrorNamingEntityCode() {
        String bad = VALID.replace("\"tier\": \"T2\"", "\"tier\": \"T9\"");
        OntologyConfigException error = assertThrows(OntologyConfigException.class, () -> load(bad));
        assertEquals("entity WORKER has unknown tier", error.getMessage());
    }

    @Test
    void baseAboveMaximumFailsWithDeterministicErrorNamingEntityCode() {
        String bad = VALID.replace("\"base_weight\": 2.5, \"max_weight\": 4.0",
                "\"base_weight\": 2.5, \"max_weight\": 2.0");
        OntologyConfigException error = assertThrows(OntologyConfigException.class, () -> load(bad));
        assertTrue(error.getMessage().contains("T2"));
    }

    @Test
    void duplicateEntityCodeIsRejected() {
        String bad = VALID.replace("{ \"code\": \"NOTE\", \"tier\": \"T1\" }",
                "{ \"code\": \"NOTE\", \"tier\": \"T1\" }, { \"code\": \"NOTE\", \"tier\": \"T1\" }");
        OntologyConfigException error = assertThrows(OntologyConfigException.class, () -> load(bad));
        assertEquals("entity NOTE is registered more than once", error.getMessage());
    }
}
