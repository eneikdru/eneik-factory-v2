package com.eneik.factory.registry;

/**
 * Test-scope effective-weight calculation mirroring the production contract:
 * {@code effective_weight = min(max_weight, base_weight * runtime_multiplier)} with a hard T1
 * ceiling of 1.5 that applies regardless of the tier's nominal max.
 */
final class EffectiveWeightCalculator {

    private static final double T1_HARD_CEILING = 1.5;

    private EffectiveWeightCalculator() {}

    static double effectiveWeight(Tier tier, double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative");
        }
        double raw = tier.baseWeight() * runtimeMultiplier;
        double capped = Math.min(tier.maxWeight(), raw);
        if (tier == Tier.T1) {
            capped = Math.min(T1_HARD_CEILING, capped);
        }
        return capped;
    }
}
