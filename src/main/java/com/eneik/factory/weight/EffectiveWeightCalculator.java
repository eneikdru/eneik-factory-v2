package com.eneik.factory.weight;

/**
 * Canonical effective-weight calculator.
 *
 * <p>Single rigid entry point for computing an entity's effective weight. Every
 * caller must go through {@link #compute(Tier, double, Double)} so that no tier
 * can escape its ceiling through any code path.
 *
 * <p>Ceilings (hard invariants):
 * <ul>
 *   <li>T3: base 5.0, ceiling 8.0</li>
 *   <li>T2: base 2.5, ceiling 4.0</li>
 *   <li>T1: base 1.0, ceiling 1.5</li>
 * </ul>
 */
public final class EffectiveWeightCalculator {

    private EffectiveWeightCalculator() {
    }

    /**
     * Computes the effective weight for the given tier and multiplier.
     *
     * @param tier       the weight tier; must not be {@code null}
     * @param baseWeight the tier base weight; must be finite and non-negative
     * @param multiplier the multiplier; must be non-null, finite and non-negative
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if any input is missing or invalid
     */
    public static double compute(Tier tier, double baseWeight, Double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier must not be null");
        }
        if (!Double.isFinite(baseWeight) || baseWeight < 0.0d) {
            throw new WeightValidationException(
                    "baseWeight must be finite and non-negative, was: " + baseWeight);
        }
        if (multiplier == null) {
            throw new WeightValidationException("multiplier must not be null");
        }
        if (!Double.isFinite(multiplier) || multiplier < 0.0d) {
            throw new WeightValidationException(
                    "multiplier must be finite and non-negative, was: " + multiplier);
        }

        double raw = baseWeight * multiplier;
        double ceiling = tier.ceiling();
        if (raw > ceiling) {
            return ceiling;
        }
        return raw;
    }
}
