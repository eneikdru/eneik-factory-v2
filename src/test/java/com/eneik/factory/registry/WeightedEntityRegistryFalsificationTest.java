package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the weighted entity registry's code validation and tier ceilings.
 *
 * <p>The central claim under test is the T3 &gt;&gt; T2 &gt;&gt; T1 ordering with a hard T1 ceiling of
 * 1.5 that no runtime multiplier can breach. The tests sweep the multiplier space rather than
 * checking a single convenient value, because a ceiling that only holds at multiplier 1.0 is not a
 * ceiling.
 */
class WeightedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0, 0.1, 0.5, 1.0, 1.5, 2.0, 5.0, 10.0, 100.0, 1000.0};
        for (double multiplier : multipliers) {
            double effective = EffectiveWeightCalculator.effectiveWeight(Tier.T1, multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight " + effective + " breached ceiling at multiplier " + multiplier);
        }
    }

    @Test
    void tierOrderingHoldsAtEveryMultiplier() {
        double[] multipliers = {0.0, 0.5, 1.0, 2.0, 10.0};
        for (double multiplier : multipliers) {
            double t1 = EffectiveWeightCalculator.effectiveWeight(Tier.T1, multiplier);
            double t2 = EffectiveWeightCalculator.effectiveWeight(Tier.T2, multiplier);
            double t3 = EffectiveWeightCalculator.effectiveWeight(Tier.T3, multiplier);
            assertTrue(t3 >= t2, "T3 must dominate T2 at multiplier " + multiplier);
            assertTrue(t2 >= t1, "T2 must dominate T1 at multiplier " + multiplier);
        }
    }

    @Test
    void negativeMultiplierIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EffectiveWeightCalculator.effectiveWeight(Tier.T1, -1.0),
                "a negative runtime multiplier must be rejected, not silently clamped");
    }

    @Test
    void registryRejectsEntityWithBlankCode() {
        WeightedEntityRegistry registry = new WeightedEntityRegistry();
        assertThrows(
                IllegalArgumentException.class,
                () -> registry.register(new WeightedEntity("  ", Tier.T1, 1.0)),
                "blank entity code must be rejected");
    }

    @Test
    void registryRejectsDuplicateCode() {
        WeightedEntityRegistry registry = new WeightedEntityRegistry();
        registry.register(new WeightedEntity("ENT-001", Tier.T2, 2.5));
        assertThrows(
                IllegalArgumentException.class,
                () -> registry.register(new WeightedEntity("ENT-001", Tier.T3, 5.0)),
                "duplicate entity code must be rejected");
    }

    @Test
    void registryReportsAllRegisteredEntities() {
        WeightedEntityRegistry registry = new WeightedEntityRegistry();
        registry.register(new WeightedEntity("ENT-001", Tier.T1, 1.0));
        registry.register(new WeightedEntity("ENT-002", Tier.T2, 2.5));
        registry.register(new WeightedEntity("ENT-003", Tier.T3, 5.0));

        List<WeightedEntity> all = registry.all();
        assertEquals(3, all.size(), "registry must report every registered entity");
    }
}
