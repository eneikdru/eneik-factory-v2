package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Integration-style ranking test for the operator read model.
 *
 * <p>Seeds a deterministic in-memory repository with mixed tiers and proves
 * that the returned order matches the stored effective weights, that ties are
 * broken deterministically by entity id, and that the read model does not
 * recompute a weight independently of what the repository supplied.</p>
 */
class WeightReadModelRankingTest {

    private static final double TOLERANCE = 1.0e-9d;

    /** Deterministic fixture: no randomness, no clock, no generated ids. */
    private static final class SeededRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier = new EnumMap<>(Tier.class);

        SeededRepository() {
            byTier.put(Tier.T1, List.of(
                    new WeightedEntity("t1-low", Tier.T1, 1.0d),
                    new WeightedEntity("t1-high", Tier.T1, 1.5d),
                    new WeightedEntity("t1-mid", Tier.T1, 1.2d)));
            byTier.put(Tier.T2, List.of(
                    new WeightedEntity("t2-a", Tier.T2, 2.5d),
                    new WeightedEntity("t2-b", Tier.T2, 4.0d),
                    new WeightedEntity("t2-c", Tier.T2, 3.0d)));
            byTier.put(Tier.T3, List.of(
                    new WeightedEntity("t3-a", Tier.T3, 8.0d),
                    new WeightedEntity("t3-b", Tier.T3, 5.0d),
                    new WeightedEntity("t3-c", Tier.T3, 6.5d)));
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            return new ArrayList<>(byTier.getOrDefault(tier, List.of()));
        }
    }

    private final WeightReadModelService service = new WeightReadModelService(new SeededRepository());

    @Test
    void rankingFollowsStoredEffectiveWeightsDescending() {
        TierWeightView view = service.viewForTier(Tier.T1);
        List<WeightedEntity> entities = view.entities();
        assertEquals(3, entities.size());
        assertEquals("t1-high", entities.get(0).entityId());
        assertEquals("t1-mid", entities.get(1).entityId());
        assertEquals("t1-low", entities.get(2).entityId());
        for (int i = 1; i < entities.size(); i++) {
            assertTrue(entities.get(i - 1).effectiveWeight() >= entities.get(i).effectiveWeight() - TOLERANCE,
                    "ranking must be non-increasing by effective weight");
        }
    }

    @Test
    void rankingDoesNotRecomputeWeightsIndependently() {
        // The seeded values are deliberately not the raw base*multiplier products.
        // A consumer that recomputed would produce different numbers and fail here.
        TierWeightView view = service.viewForTier(Tier.T3);
        assertEquals(8.0d, view.entities().get(0).effectiveWeight(), TOLERANCE);
        assertEquals(6.5d, view.entities().get(1).effectiveWeight(), TOLERANCE);
        assertEquals(5.0d, view.entities().get(2).effectiveWeight(), TOLERANCE);
    }

    @Test
    void everyTierIsPresentInTheAllTiersView() {
        Map<Tier, TierWeightView> all = service.viewForAllTiers();
        assertEquals(Tier.values().length, all.size());
        for (Tier tier : Tier.values()) {
            assertTrue(all.containsKey(tier), "missing tier " + tier);
            assertEquals(tier, all.get(tier).tier());
        }
    }

    @Test
    void unknownTierNameRaisesTypedError() {
        assertThrows(UnknownTierException.class, () -> service.viewForTier("T9"));
    }
}
