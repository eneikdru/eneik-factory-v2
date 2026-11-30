package com.eneik.factory.weight;

/**
 * Canonical effective-weight calculator.
 *
 * <p>Single source of truth for weight computation: every code path that needs an
 * effective weight must go through {@link #compute(Tier, Double)}. The result is
 * always clamped to the tier ceiling, so no tier can escape its cap regardless of
 * the multiplier supplied.
 *
 * <p>Determinism: the computation is a pure function of its arguments using only
 * {@code Math.min} on doubles, so identical inputs produce bit-identical outputs.
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for the given tier and multiplier.
     *
     * @param tier       the weight tier; must not be {@code null}
     * @param multiplier the multiplier; must be present and non-negative
     * @return the effective weight, clamped to {@code tier.ceiling()}
     * @throws WeightValidationException if the tier is missing, the multiplier is
     *                                   missing, negative, or not finite
     */
    public double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier", "tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException("multiplier", "multiplier must not be null");
        }
        if (multiplier.isNaN() || multiplier.isInfinite()) {
            throw new WeightValidationException("multiplier", "multiplier must be finite");
        }
        if (multiplier < 0.0d) {
            throw new WeightValidationException("multiplier", "multiplier must be non-negative");
        }

        double raw = tier.baseWeight() * multiplier;
        return Math.min(raw, tier.ceiling());
    }
}
