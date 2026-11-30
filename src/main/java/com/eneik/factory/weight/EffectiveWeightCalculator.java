package com.eneik.factory.weight;

/**
 * Canonical effective-weight calculator.
 *
 * <p>This is the single code path that produces an effective weight. It applies the
 * tier base weight, multiplies by the supplied multiplier, and clamps the result to
 * the tier ceiling. The clamp is applied unconditionally, so no tier can escape its
 * ceiling through any multiplier value.
 *
 * <p>Computation is deterministic: the same inputs always produce a bit-identical
 * result. No randomness, clock, or generated identifier participates.
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for the given tier and multiplier.
     *
     * @param tier       the weight tier; must not be {@code null}
     * @param multiplier the multiplier; must be finite and non-negative
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if the tier is missing or the multiplier is
     *                                   missing, negative, or not finite
     */
    public double compute(Tier tier, Double multiplier) throws WeightValidationException {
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
            throw new WeightValidationException("multiplier", "multiplier must not be negative");
        }

        double raw = tier.baseWeight() * multiplier;
        double ceiling = tier.ceiling();
        return raw > ceiling ? ceiling : raw;
    }
}
