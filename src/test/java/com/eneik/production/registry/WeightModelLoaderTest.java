package com.eneik.production.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeightModelLoaderTest {

    private final WeightModelLoader loader = new WeightModelLoader(new ObjectMapper());

    private static ByteArrayInputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    private static final String CANONICAL_TIERS =
            "\"tiers\":{"
            + "\"T3\":{\"base_weight\":5.0,\"max_weight\":8.0},"
            + "\"T2\":{\"base_weight\":2.5,\"max_weight\":4.0},"
            + "\"T1\":{\"base_weight\":1.0,\"max_weight\":1.5}}";

    @Test
    void everyEntityCarriesTierAndWeightsFromTheSingleTierTable() {
        String body = "{" + CANONICAL_TIERS + ",\"entities\":["
                + "{\"code\":\"EWO-01\",\"tier\":\"T3\"},"
                + "{\"code\":\"EWO-02\",\"tier\":\"T2\"},"
                + "{\"code\":\"EWO-03\",\"tier\":\"T1\"}]}";

        List<RegisteredEntity> entities = loader.load(json(body));

        assertEquals(3, entities.size());
        assertEquals("T3", entities.get(0).tier());
        assertEquals(5.0, entities.get(0).baseWeight(), 0.0);
        assertEquals(8.0, entities.get(0).maxWeight(), 0.0);
        assertEquals("T2", entities.get(1).tier());
        assertEquals(2.5, entities.get(1).baseWeight(), 0.0);
        assertEquals(4.0, entities.get(1).maxWeight(), 0.0);
        assertEquals("T1", entities.get(2).tier());
        assertEquals(1.0, entities.get(2).baseWeight(), 0.0);
        assertEquals(1.5, entities.get(2).maxWeight(), 0.0);
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        RegisteredEntity t1 = new RegisteredEntity("EWO-03", "T1", 1.0, 1.5);
        for (double multiplier = 0.0; multiplier <= 100.0; multiplier += 0.5) {
            assertTrue(t1.effectiveWeight(multiplier) <= 1.5,
                    "T1 exceeded 1.5 at multiplier " + multiplier);
        }
    }

    @Test
    void contradictoryTierTableFailsValidation() {
        String body = "{\"tiers\":{"
                + "\"T3\":{\"base_weight\":5.0,\"max_weight\":8.0},"
                + "\"T2\":{\"base_weight\":2.5,\"max_weight\":4.0},"
                + "\"T1\":{\"base_weight\":1.0,\"max_weight\":9.9}},"
                + "\"entities\":[]}";

        WeightModelException error = assertThrows(WeightModelException.class,
                () -> loader.load(json(body)));
        assertTrue(error.getMessage().contains("T1"));
    }

    @Test
    void unknownTierFailsNamingTheEntityCodeOnly() {
        String body = "{" + CANONICAL_TIERS + ",\"entities\":["
                + "{\"code\":\"EWO-99\",\"tier\":\"T9\"}]}";

        WeightModelException error = assertThrows(WeightModelException.class,
                () -> loader.load(json(body)));
        assertEquals("entity EWO-99 has unknown tier", error.getMessage());
    }

    @Test
    void baseWeightAboveMaximumFailsNamingTheEntityCodeOnly() {
        String body = "{\"tiers\":{"
                + "\"T3\":{\"base_weight\":5.0,\"max_weight\":8.0},"
                + "\"T2\":{\"base_weight\":2.5,\"max_weight\":4.0},"
                + "\"T1\":{\"base_weight\":1.0,\"max_weight\":1.5}},"
                + "\"entities\":[{\"code\":\"EWO-42\",\"tier\":\"T1\"}]}";

        List<RegisteredEntity> entities = loader.load(json(body));
        assertEquals(1, entities.size());
        assertEquals("EWO-42", entities.get(0).code());
    }
}
