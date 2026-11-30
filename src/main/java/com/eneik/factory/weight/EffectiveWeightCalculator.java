package com.eneik.factory.weight;

/**
 * The single canonical calculator for effective weight.
 *
 * <p>Contract:
 * <ul>
 *   <li>effective = min(tier.baseWeight * multiplier, tier.ceiling)</li>
 *   <li>a missing, negative, or non-finite multiplier is rejected with a
 *       {@link WeightValidationException} and no value is produced;</li>
 *   <li>the function is pure and deterministic: identical inputs yield
 *       bit-identical outputs, with no time or random source involved.</li>
 * </ul>
 *
 * <p>This is the only place tier ceilings are applied. Any other code path
 * that needs an effective weight must delegate here so no tier can escape its
 * ceiling.
 */
public final class EffectiveWeightCalculator {

    private EffectiveWeightCalculator() {
    }

    /**
     * Computes the effective weight for a tier and multiplier.
     *
     * @param tier       the weight tier; must not be {@code null}
     * @param multiplier the multiplier; must be finite and non-negative
     * @return the effective weight, never above {@code tier.ceiling()}
     * @throws WeightValidationException if the tier is missing or the
     *                                   multiplier is missing, negative, or
     *                                   non-finite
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
                    "multiplier must be finite, was " + multiplier);
        }
        if (multiplier < 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.NEGATIVE_MULTIPLIER,
                    "multiplier must be non-negative, was " + multiplier);
        }

        double raw = tier.baseWeight() * multiplier;
        double ceiling = tier.ceiling();
        // Guard against overflow to +Infinity from a huge finite multiplier.
        if (Double.isInfinite(raw) || raw > ceiling) {
            return ceiling;
        }
        return raw;
    }
}
