package com.eneik.factory.weight;

/**
 * The single canonical calculator for effective weight.
 *
 * <p>Contract:
 * <ul>
 *   <li>effective = clamp(tier.baseWeight() * multiplier, 0, tier.ceiling())</li>
 *   <li>a tier can never exceed its ceiling, whatever the multiplier</li>
 *   <li>invalid input raises {@link InvalidWeightInputException}; nothing is persisted</li>
 *   <li>pure function: identical inputs produce bit-identical outputs</li>
 * </ul>
 */
public final class EffectiveWeightCalculator {

    private EffectiveWeightCalculator() {
    }

    /**
     * Computes the effective weight for a tier and multiplier.
     *
     * @param tier       the entity tier; must not be {@code null}
     * @param multiplier the weight multiplier; must be finite and non-negative
     * @return the effective weight, never above {@code tier.ceiling()}
     * @throws InvalidWeightInputException if the tier is missing or the multiplier is
     *                                     missing, negative, NaN or infinite
     */
    public static double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new InvalidWeightInputException(
                    InvalidWeightInputException.Reason.MISSING_TIER,
                    "tier must not be null");
        }
        if (multiplier == null) {
            throw new InvalidWeightInputException(
                    InvalidWeightInputException.Reason.MISSING_MULTIPLIER,
                    "multiplier must not be null");
        }
        double m = multiplier;
        if (Double.isNaN(m) || Double.isInfinite(m)) {
            throw new InvalidWeightInputException(
                    InvalidWeightInputException.Reason.NON_FINITE_MULTIPLIER,
                    "multiplier must be finite, got " + m);
        }
        if (m < 0.0d) {
            throw new InvalidWeightInputException(
                    InvalidWeightInputException.Reason.NEGATIVE_MULTIPLIER,
                    "multiplier must be non-negative, got " + m);
        }

        double raw = tier.baseWeight() * m;
        double ceiling = tier.ceiling();

        // Single clamp step: the only place a ceiling is applied.
        if (raw > ceiling) {
            return ceiling;
        }
        if (raw < 0.0d) {
            return 0.0d;
        }
        return raw;
    }
}
