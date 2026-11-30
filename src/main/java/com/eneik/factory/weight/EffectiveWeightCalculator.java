package com.eneik.factory.weight;

/**
 * Canonical effective-weight calculator.
 *
 * <p>Single rigid referent for the tier-cap invariant: every code path that needs an
 * effective weight MUST go through {@link #compute(Tier, Double)}. The result is
 * clamped to the tier ceiling, so no multiplier (including 1e9) can escape it.
 *
 * <p>Pure and deterministic: no time, no randomness, no I/O. Repeated calls with the
 * same inputs return bit-identical doubles.
 */
public final class EffectiveWeightCalculator {

    private EffectiveWeightCalculator() {
    }

    /**
     * Compute the effective weight for a tier and multiplier.
     *
     * @param tier       the weight tier (must not be null)
     * @param multiplier the multiplier (must not be null, must be finite and >= 0)
     * @return {@code min(tier.baseWeight() * multiplier, tier.ceiling())}
     * @throws WeightValidationException if inputs are invalid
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
        if (multiplier.isNaN() || multiplier.isInfinite()) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.NON_FINITE_MULTIPLIER,
                    "multiplier must be finite, got: " + multiplier);
        }
        if (multiplier < 0.0) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.NEGATIVE_MULTIPLIER,
                    "multiplier must be >= 0, got: " + multiplier);
        }

        double raw = tier.baseWeight() * multiplier;
        return Math.min(raw, tier.ceiling());
    }
}
