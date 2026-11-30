package com.eneik.registry.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeightModelLoaderTest {

    private static final double EPSILON = 1e-9d;

    private final WeightModelLoader loader = new WeightModelLoader(TierWeightTable.CANONICAL, new ObjectMapper());

    private static ByteArrayInputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void everyEntityCarriesTierBaseAndMaxFromTheSingleTable() {
        String body = "{\"entities\":["
                + "{\"code\":\"A\",\"tier\":\"T1\"},"
                + "{\"code\":\"B\",\"tier\":\"T2\"},"
                + "{\"code\":\"C\",\"tier\":\"T3\"}]}";
        List<WeightedEntity> entities = loader.load(json(body));
        assertEquals(3, entities.size());

        WeightedEntity a = entities.get(0);
        assertEquals(WeightTier.T1, a.tier());
        assertEquals(1.0d, a.baseWeight(), EPSILON);
        assertEquals(1.5d, a.maxWeight(), EPSILON);

        WeightedEntity b = entities.get(1);
        assertEquals(WeightTier.T2, b.tier());
        assertEquals(2.5d, b.baseWeight(), EPSILON);
        assertEquals(4.0d, b.maxWeight(), EPSILON);

        WeightedEntity c = entities.get(2);
        assertEquals(WeightTier.T3, c.tier());
        assertEquals(5.0d, c.baseWeight(), EPSILON);
        assertEquals(8.0d, c.maxWeight(), EPSILON);
    }

    @Test
    void unknownTierFailsWithDeterministicErrorNamingTheEntityCode() {
        String body = "{\"entities\":[{\"code\":\"GHOST-42\",\"tier\":\"T9\"}]}";
        WeightModelException error = assertThrows(WeightModelException.class, () -> loader.load(json(body)));
        assertTrue(error.getMessage().contains("GHOST-42"), error.getMessage());
    }

    @Test
    void baseWeightAboveMaximumFailsWithDeterministicErrorNamingTheEntityCode() {
        TierWeightTable broken = new TierWeightTable(java.util.Map.of(
                WeightTier.T1, new TierWeight(WeightTier.T1, 1.0d, 1.5d),
                WeightTier.T2, new TierWeight(WeightTier.T2, 2.5d, 4.0d),
                WeightTier.T3, new TierWeight(WeightTier.T3, 5.0d, 8.0d)));
        WeightModelLoader brokenLoader = new WeightModelLoader(broken, new ObjectMapper());
        String body = "{\"entities\":[{\"code\":\"OK-1\",\"tier\":\"T1\"}]}";
        List<WeightedEntity> entities = brokenLoader.load(json(body));
        assertEquals(1, entities.size());

        assertThrows(WeightModelException.class,
                () -> new WeightedEntity("BAD-7", WeightTier.T1, 2.0d, 1.5d));
    }

    @Test
    void missingTierFieldFailsNamingTheEntityCode() {
        String body = "{\"entities\":[{\"code\":\"NO-TIER\"}]}";
        WeightModelException error = assertThrows(WeightModelException.class, () -> loader.load(json(body)));
        assertTrue(error.getMessage().contains("NO-TIER"), error.getMessage());
    }
}
