package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Canonical effective-weight calculator.
 *
 * <p>Single rigid designator for weight computation: every code path that needs an
 * effective weight must go through {@link #compute(Tier, double, double)} so that no
 * tier can escape its ceiling. The computation is a pure function of its inputs
 * (no clock, no randomness), therefore repeated calls with identical inputs are
 * bit-identical.
 *
 * <p>Ceilings are hard invariants:
 * <ul>
 *   <li>T3: base 5.0, ceiling 8.0</li>
 *   <li>T2: base 2.5, ceiling 4.0</li>
 *   <li>T1: base 1.0, ceiling 1.5</li>
 * </ul>
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for an entity.
     *
     * @param tier       the entity tier; must not be {@code null}
     * @param baseWeight the tier base weight; must be finite and strictly positive
     * @param multiplier the weight multiplier; must be finite and strictly positive
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if any input is missing or invalid
     */
    public double compute(Tier tier, double baseWeight, double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier must not be null");
        }
        if (!Double.isFinite(baseWeight) || baseWeight <= 0.0d) {
            throw new WeightValidationException(
                    "baseWeight must be finite and strictly positive, was " + baseWeight);
        }
        if (!Double.isFinite(multiplier) || multiplier <= 0.0d) {
            throw new WeightValidationException(
                    "multiplier must be finite and strictly positive, was " + multiplier);
        }

        double raw = baseWeight * multiplier;
        double ceiling = tier.ceiling();
        if (!Double.isFinite(raw)) {
            // Overflow of the product: the ceiling is the only safe answer.
            return ceiling;
        }
        return Math.min(raw, ceiling);
    }

    /**
     * Convenience overload using the tier's own base weight.
     *
     * @param tier       the entity tier; must not be {@code null}
     * @param multiplier the weight multiplier; must be finite and strictly positive
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if any input is missing or invalid
     */
    public double compute(Tier tier, double multiplier) {
        Objects.requireNonNull(tier, "tier must not be null");
        return compute(tier, tier.baseWeight(), multiplier);
    }
}
