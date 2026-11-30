package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EntityRegistryLoaderTest {

    private final EntityRegistryLoader loader =
            new EntityRegistryLoader(TierWeightTable.canonical());

    @Test
    void everyEntityCarriesTierBaseAndMaxFromTierTable() {
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("EWO-01", "T3");
        entities.put("EWO-02", "T2");
        entities.put("EWO-03", "T1");

        List<RegisteredEntity> loaded = loader.load(entities);

        assertEquals(3, loaded.size());
        assertEquals("T3", loaded.get(0).tier());
        assertEquals(5.0d, loaded.get(0).baseWeight(), 0.0d);
        assertEquals(8.0d, loaded.get(0).maxWeight(), 0.0d);
        assertEquals("T2", loaded.get(1).tier());
        assertEquals(2.5d, loaded.get(1).baseWeight(), 0.0d);
        assertEquals(4.0d, loaded.get(1).maxWeight(), 0.0d);
        assertEquals("T1", loaded.get(2).tier());
        assertEquals(1.0d, loaded.get(2).baseWeight(), 0.0d);
        assertEquals(1.5d, loaded.get(2).maxWeight(), 0.0d);
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("EWO-03", "T1");
        RegisteredEntity entity = loader.load(entities).get(0);
        double[] multipliers = {0.0d, 0.5d, 1.0d, 2.0d, 10.0d, 1000.0d};
        for (double multiplier : multipliers) {
            double effective = entity.effectiveWeight(multiplier);
            if (effective > 1.5d) {
                throw new AssertionError(
                        "T1 exceeded ceiling at multiplier " + multiplier + ": " + effective);
            }
        }
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("EWO-99", "T9");
        EntityIngestionException error =
                assertThrows(EntityIngestionException.class, () -> loader.load(entities));
        assertEquals("EWO-99", error.getMessage());
        assertEquals("EWO-99", error.entityCode());
    }

    @Test
    void baseAboveMaxFailsNamingEntityCodeOnly() {
        Map<String, TierWeight> broken = new LinkedHashMap<>();
        broken.put("T1", new TierWeight("T1", 2.0d, 1.5d));
        broken.put("T2", new TierWeight("T2", 2.5d, 4.0d));
        broken.put("T3", new TierWeight("T3", 5.0d, 8.0d));
        EntityRegistryLoader brokenLoader =
                new EntityRegistryLoader(new TierWeightTableAccessor().wrap(broken));
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("EWO-77", "T1");
        EntityIngestionException error =
                assertThrows(EntityIngestionException.class, () -> brokenLoader.load(entities));
        assertEquals("EWO-77", error.getMessage());
    }

    /**
     * Test-only accessor that builds a TierWeightTable without canonical
     * validation, so the base-above-max guard can be exercised.
     */
    private static final class TierWeightTableAccessor {
        TierWeightTable wrap(Map<String, TierWeight> tiers) {
            return TierWeightTableTestSupport.of(tiers);
        }
    }
}
