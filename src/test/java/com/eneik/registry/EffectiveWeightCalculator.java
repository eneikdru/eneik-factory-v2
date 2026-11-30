package com.eneik.registry;

/**
 * Test-support calculator for effective entity weights.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier), with T1 additionally
 * hard-capped at 1.5 regardless of the tier table's max_weight.
 */
final class EffectiveWeightCalculator {

    private EffectiveWeightCalculator() {
    }

    static double effectiveWeight(Tier tier, double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0) {
            throw new IllegalArgumentException("runtime multiplier must be non-negative: " + runtimeMultiplier);
        }
        double base = baseWeight(tier);
        double max = maxWeight(tier);
        double computed = base * runtimeMultiplier;
        double capped = Math.min(max, computed);
        if (tier == Tier.T1) {
            capped = Math.min(1.5, capped);
        }
        return capped;
    }

    private static double baseWeight(Tier tier) {
        return switch (tier) {
            case T1 -> 1.0;
            case T2 -> 2.5;
            case T3 -> 5.0;
        };
    }

    private static double maxWeight(Tier tier) {
        return switch (tier) {
            case T1 -> 1.5;
            case T2 -> 4.0;
            case T3 -> 8.0;
        };
    }
}
