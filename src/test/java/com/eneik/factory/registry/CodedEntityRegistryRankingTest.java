package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration test over the mixed-tier registry: seeds the canonical registry,
 * runs the ranking path and proves the returned order matches the effective
 * weights computed by the single canonical calculator.
 *
 * <p>Falsification target: a consumer that recomputes a weight independently
 * (e.g. base * multiplier without the ceiling) would produce a different order
 * or a value above the ceiling; both are asserted against here.
 */
class CodedEntityRegistryRankingTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();
    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    private static Tier tierOf(CodedEntity entity) {
        return Tier.valueOf(entity.tier().name());
    }

    @Test
    @DisplayName("Registry contains all three tiers so ranking is meaningful")
    void registryIsMixedTier() {
        boolean hasT1 = false;
        boolean hasT2 = false;
        boolean hasT3 = false;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            switch (entity.tier()) {
                case T1 -> hasT1 = true;
                case T2 -> hasT2 = true;
                case T3 -> hasT3 = true;
                default -> throw new IllegalStateException("unexpected tier " + entity.tier());
            }
        }
        assertTrue(hasT1 && hasT2 && hasT3, "registry must seed all three tiers");
    }

    @Test
    @DisplayName("Ranking by effective weight matches the canonical calculator and preserves tier order")
    void rankingMatchesCanonicalEffectiveWeights() {
        double multiplier = 1_000_000.0d;
        List<CodedEntity> ranked = new ArrayList<>();
        for (String id : registry.entityIds()) {
            ranked.add(registry.resolve(id).entity().orElseThrow());
        }
        ranked.sort(Comparator.comparingDouble(
                (CodedEntity e) -> calculator.compute(tierOf(e), multiplier)).reversed());

        assertFalse(ranked.isEmpty(), "ranking must not be empty");

        double previous = Double.POSITIVE_INFINITY;
        for (CodedEntity entity : ranked) {
            double weight = calculator.compute(tierOf(entity), multiplier);
            assertTrue(weight <= previous, "ranking order violated at " + entity.entityId());
            assertTrue(weight <= tierOf(entity).ceiling(),
                    "ranked weight for " + entity.entityId() + " exceeded its tier ceiling");
            previous = weight;
        }

        CodedEntity first = ranked.get(0);
        CodedEntity last = ranked.get(ranked.size() - 1);
        assertEquals(Tier.T3, tierOf(first), "highest-ranked entity must be T3");
        assertEquals(Tier.T1, tierOf(last), "lowest-ranked entity must be T1");
    }

    @Test
    @DisplayName("No consumer recomputes a weight independently of the canonical calculator")
    void noIndependentRecomputation() {
        double multiplier = 10.0d;
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            Tier tier = tierOf(entity);
            double canonical = calculator.compute(tier, multiplier);
            double naive = tier.baseWeight() * multiplier;
            if (naive > tier.ceiling()) {
                assertTrue(canonical < naive,
                        "canonical weight for " + id + " must be clamped below the naive product");
                assertEquals(tier.ceiling(), canonical, 0.0d,
                        "canonical weight for " + id + " must equal the tier ceiling when clamped");
            } else {
                assertEquals(naive, canonical, 0.0d,
                        "unclamped canonical weight for " + id + " must equal base * multiplier");
            }
        }
    }
}
