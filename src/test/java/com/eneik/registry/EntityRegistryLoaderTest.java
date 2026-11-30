package com.eneik.registry;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityRegistryLoaderTest {

    private static InputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    private static final String VALID = "{\n"
            + "  \"tiers\": {\n"
            + "    \"T1\": { \"base_weight\": 1.0, \"max_weight\": 1.5 },\n"
            + "    \"T2\": { \"base_weight\": 2.5, \"max_weight\": 4.0 },\n"
            + "    \"T3\": { \"base_weight\": 5.0, \"max_weight\": 8.0 }\n"
            + "  },\n"
            + "  \"entities\": [\n"
            + "    { \"code\": \"A\", \"tier\": \"T3\" },\n"
            + "    { \"code\": \"B\", \"tier\": \"T2\" },\n"
            + "    { \"code\": \"C\", \"tier\": \"T1\" }\n"
            + "  ]\n"
            + "}\n";

    @Test
    void loadsEntitiesWithTierWeightsFromSingleTable() throws Exception {
        List<RegistryEntity> entities = new EntityRegistryLoader().load(json(VALID));
        assertEquals(3, entities.size());

        RegistryEntity a = entities.get(0);
        assertEquals("A", a.code());
        assertEquals("T3", a.tier());
        assertEquals(5.0d, a.baseWeight(), 0.0d);
        assertEquals(8.0d, a.maxWeight(), 0.0d);

        RegistryEntity b = entities.get(1);
        assertEquals("T2", b.tier());
        assertEquals(2.5d, b.baseWeight(), 0.0d);
        assertEquals(4.0d, b.maxWeight(), 0.0d);

        RegistryEntity c = entities.get(2);
        assertEquals("T1", c.tier());
        assertEquals(1.0d, c.baseWeight(), 0.0d);
        assertEquals(1.5d, c.maxWeight(), 0.0d);
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() throws Exception {
        List<RegistryEntity> entities = new EntityRegistryLoader().load(json(VALID));
        RegistryEntity t1 = entities.get(2);
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1000.0d};
        for (double m : multipliers) {
            assertTrue(t1.effectiveWeight(m) <= 1.5d,
                    "T1 exceeded 1.5 at multiplier " + m);
        }
    }

    @Test
    void tierOrderingIsStoredFact() throws Exception {
        List<RegistryEntity> entities = new EntityRegistryLoader().load(json(VALID));
        double t3 = entities.get(0).baseWeight();
        double t2 = entities.get(1).baseWeight();
        double t1 = entities.get(2).baseWeight();
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    void contradictingTierTableFailsValidation() {
        String bad = VALID.replace("\"base_weight\": 5.0", "\"base_weight\": 6.0");
        RegistryValidationException ex = assertThrows(RegistryValidationException.class,
                () -> new EntityRegistryLoader().load(json(bad)));
        assertTrue(ex.getMessage().contains("T3"), ex.getMessage());
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        String bad = VALID.replace("\"tier\": \"T2\"", "\"tier\": \"T9\"");
        RegistryValidationException ex = assertThrows(RegistryValidationException.class,
                () -> new EntityRegistryLoader().load(json(bad)));
        assertTrue(ex.getMessage().contains("B"), ex.getMessage());
        assertTrue(ex.getMessage().contains("T9"), ex.getMessage());
    }

    @Test
    void baseAboveMaxFailsNamingEntityCodeOnly() {
        String bad = VALID.replace("\"base_weight\": 1.0, \"max_weight\": 1.5",
                "\"base_weight\": 2.0, \"max_weight\": 1.5");
        RegistryValidationException ex = assertThrows(RegistryValidationException.class,
                () -> new EntityRegistryLoader().load(json(bad)));
        assertTrue(ex.getMessage().contains("T1"), ex.getMessage());
    }
}
