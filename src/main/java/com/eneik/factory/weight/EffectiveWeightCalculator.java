package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Single resolver for effective weights.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
 *
 * <p>The result records which term decided the value (product or cap) so that
 * every ranking consumer receives the same defensible number and can explain it.
 */
public final class EffectiveWeightCalculator {

    public EffectiveWeight resolve(Tier tier, double runtimeMultiplier) {
        Objects.requireNonNull(tier, "tier");
        validateMultiplier(runtimeMultiplier);

        double base = tier.baseWeight();
        double max = tier.maxWeight();
        double product = base * runtimeMultiplier;

        if (product >= max) {
            return new EffectiveWeight(max, EffectiveWeight.DecidedBy.CAP, base, runtimeMultiplier, max);
        }
        return new EffectiveWeight(product, EffectiveWeight.DecidedBy.PRODUCT, base, runtimeMultiplier, max);
    }

    private static void validateMultiplier(double runtimeMultiplier) {
        if (Double.isNaN(runtimeMultiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NON_NUMERIC_MULTIPLIER,
                    "runtime_multiplier is NaN");
        }
        if (Double.isInfinite(runtimeMultiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NON_FINITE_MULTIPLIER,
                    "runtime_multiplier is infinite: " + runtimeMultiplier);
        }
        if (runtimeMultiplier < 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NEGATIVE_MULTIPLIER,
                    "runtime_multiplier must be >= 0, got " + runtimeMultiplier);
        }
    }
}
