package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class WeightReadModelControllerTest {

    private static final double EPSILON = 1e-9d;

    private static final class FixedRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier;

        FixedRepository(Map<Tier, List<WeightedEntity>> byTier) {
            this.byTier = byTier;
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            List<WeightedEntity> entities = byTier.get(tier);
            return entities == null ? List.of() : new ArrayList<>(entities);
        }
    }

    private static WeightReadModelController controller() {
        FixedRepository repository = new FixedRepository(Map.of(
                Tier.T1, List.of(new WeightedEntity("ENT-001", Tier.T1, 1.0d)),
                Tier.T3, List.of(
                        new WeightedEntity("ENT-020", Tier.T3, 5.0d),
                        new WeightedEntity("ENT-021", Tier.T3, 8.0d))));
        return new WeightReadModelController(new WeightReadModelService(repository));
    }

    @SuppressWarnings("unchecked")
    @Test
    void tierEndpointEchoesTierAndSortsDescending() {
        Map<String, Object> body = controller().tier("T3");

        assertEquals("T3", body.get("tier"));
        List<Map<String, Object>> entities = (List<Map<String, Object>>) body.get("entities");
        assertEquals(2, entities.size());
        assertEquals("ENT-021", entities.get(0).get("entityId"));
        assertEquals(8.0d, ((Number) entities.get(0).get("effectiveWeight")).doubleValue(), EPSILON);
    }

    @SuppressWarnings("unchecked")
    @Test
    void emptyTierReturnsEmptyCollectionWithTierEchoed() {
        Map<String, Object> body = controller().tier("T2");

        assertEquals("T2", body.get("tier"));
        assertTrue(((List<Map<String, Object>>) body.get("entities")).isEmpty());
    }

    @Test
    void unknownTierMapsToBadRequest() {
        ResponseEntity<Map<String, Object>> response =
                controller().unknownTier(new UnknownTierException("T9"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("unknown_tier", response.getBody().get("error"));
        assertEquals("T9", response.getBody().get("requestedTier"));
    }
}
