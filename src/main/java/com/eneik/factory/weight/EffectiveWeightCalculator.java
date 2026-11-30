package com.eneik.factory.weight;

/**
 * Canonical calculator of effective weight.
 *
 * <p>Single source of truth for weight computation. The result is always
 * {@code min(tier.baseWeight() * multiplier, tier.ceiling())}, so a tier can never escape its
 * ceiling through any code path. The computation is pure: the same inputs always produce a
 * bit-identical result, with no shared mutable state and no floating-point drift between calls.
 */
public final class EffectiveWeightCalculator {

    private EffectiveWeightCalculator() {
    }

    /**
     * Computes the effective weight of an entity.
     *
     * @param tier       the tier of the entity; must not be {@code null}
     * @param multiplier the multiplier applied to the tier base weight; must be present, finite and
     *                   non-negative
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if the tier is missing or the multiplier is missing,
     *                                   negative or non-finite
     */
    public static double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.MISSING_TIER,
                    "tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.MISSING_MULTIPLIER,
                    "multiplier must not be null");
        }
        if (Double.isNaN(multiplier) || Double.isInfinite(multiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.NON_FINITE_MULTIPLIER,
                    "multiplier must be finite, got " + multiplier);
        }
        if (multiplier < 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.NEGATIVE_MULTIPLIER,
                    "multiplier must be non-negative, got " + multiplier);
        }

        double raw = tier.baseWeight() * multiplier;
        if (Double.isNaN(raw) || raw > tier.ceiling()) {
            return tier.ceiling();
        }
        return raw;
    }
}
