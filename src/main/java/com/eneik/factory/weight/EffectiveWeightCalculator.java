package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Resolves the effective weight of an entity as
 * {@code min(max_weight, base_weight * runtime_multiplier)}.
 *
 * <p>Rigid designation (BARCAN-TAG-02): the formula and the tier ceilings are
 * fixed here and nowhere else. Every ranking consumer receives the same
 * defensible number from this single resolver.</p>
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for the given tier and runtime multiplier.
     *
     * @param tier              the weight tier (T1/T2/T3) supplying base and cap
     * @param runtimeMultiplier the runtime multiplier; must be finite and non-negative
     * @return the resolved effective weight, including which term decided it
     * @throws WeightValidationException if the multiplier is non-numeric, negative,
     *                                   NaN or infinite
     */
    public EffectiveWeight resolve(Tier tier, double runtimeMultiplier) {
        Objects.requireNonNull(tier, "tier must not be null");
        validateMultiplier(runtimeMultiplier);

        double base = tier.baseWeight();
        double cap = tier.maxWeight();
        double product = base * runtimeMultiplier;

        if (product > cap) {
            return new EffectiveWeight(cap, EffectiveWeight.DecidingTerm.CAP);
        }
        return new EffectiveWeight(product, EffectiveWeight.DecidingTerm.PRODUCT);
    }

    private static void validateMultiplier(double runtimeMultiplier) {
        if (Double.isNaN(runtimeMultiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER,
                    "runtime_multiplier must be a number, got NaN");
        }
        if (Double.isInfinite(runtimeMultiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NOT_FINITE,
                    "runtime_multiplier must be finite, got " + runtimeMultiplier);
        }
        if (runtimeMultiplier < 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NEGATIVE,
                    "runtime_multiplier must be non-negative, got " + runtimeMultiplier);
        }
    }
}
