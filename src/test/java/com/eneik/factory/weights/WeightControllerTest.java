package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightControllerTest {

    private WeightController controllerWith(List<WeightedEntity> snapshots) {
        return new WeightController(
                new WeightQueryService(new InMemoryWeightRepository(snapshots)));
    }

    @Test
    void knownTierReturnsSortedEntities() {
        WeightController controller = controllerWith(List.of(
                new WeightedEntity("ENT-001", Tier.T3, 6.0d),
                new WeightedEntity("ENT-002", Tier.T3, 7.5d)));

        WeightResponse response = controller.queryTier("T3");

        assertEquals(200, response.status());
        assertEquals("T3", response.body().get("tier"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> entities =
                (List<Map<String, Object>>) response.body().get("entities");
        assertEquals(2, entities.size());
        assertEquals("ENT-002", entities.get(0).get("entityId"));
        assertEquals("ENT-001", entities.get(1).get("entityId"));
    }

    @Test
    void emptyTierReturnsEmptyCollectionWithTierEchoed() {
        WeightController controller = controllerWith(List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d)));

        WeightResponse response = controller.queryTier("T2");

        assertEquals(200, response.status());
        assertEquals("T2", response.body().get("tier"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> entities =
                (List<Map<String, Object>>) response.body().get("entities");
        assertTrue(entities.isEmpty());
    }

    @Test
    void unknownTierReturnsBadRequest() {
        WeightController controller = controllerWith(List.of());

        WeightResponse response = controller.queryTier("T9");

        assertEquals(400, response.status());
        assertEquals("UNKNOWN_TIER", response.body().get("error"));
    }

    @Test
    void nullTierReturnsBadRequest() {
        WeightController controller = controllerWith(List.of());

        WeightResponse response = controller.queryTier(null);

        assertEquals(400, response.status());
    }

    @Test
    void allTiersReturnsEveryTierKey() {
        WeightController controller = controllerWith(List.of(
                new WeightedEntity("ENT-001", Tier.T2, 3.0d)));

        WeightResponse response = controller.queryAll();

        assertEquals(200, response.status());
        assertTrue(response.body().containsKey("T1"));
        assertTrue(response.body().containsKey("T2"));
        assertTrue(response.body().containsKey("T3"));
    }
}
