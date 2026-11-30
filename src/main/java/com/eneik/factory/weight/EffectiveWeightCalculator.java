package com.eneik.factory.weight;

/**
 * Canonical effective-weight calculator.
 *
 * <p>This is the single choke point for weight computation in the system. Every
 * caller that needs an effective weight MUST go through this class so that no
 * tier can escape its ceiling through any code path.
 *
 * <p>Contract (rigid, do not change without versioning):
 * <ul>
 *   <li>{@code effective = min(base * multiplier, tier.ceiling())}</li>
 *   <li>{@code base} must be finite and strictly positive.</li>
 *   <li>{@code multiplier} must be finite and strictly positive.</li>
 *   <li>The result is deterministic: identical inputs yield bit-identical
 *       outputs, because the computation uses only IEEE-754 double arithmetic
 *       with a fixed operation order and no time, random, or locale inputs.</li>
 * </ul>
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for the given tier, base weight and multiplier.
     *
     * @param tier       the weight tier whose ceiling caps the result; must not be null
     * @param baseWeight the tier base weight; must be finite and strictly positive
     * @param multiplier the caller-supplied multiplier; must be finite and strictly positive
     * @return the effective weight, never exceeding {@code tier.ceiling()}
     * @throws WeightValidationException if any input is null, non-finite, or non-positive
     */
    public double compute(Tier tier, double baseWeight, double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier must not be null");
        }
        requireFinitePositive("baseWeight", baseWeight);
        requireFinitePositive("multiplier", multiplier);

        double raw = baseWeight * multiplier;
        double ceiling = tier.ceiling();

        // NaN can only appear here if baseWeight * multiplier overflowed to
        // infinity and was then compared; guard explicitly so the ceiling is
        // never bypassed by a non-finite intermediate value.
        if (Double.isNaN(raw)) {
            throw new WeightValidationException(
                    "effective weight computation produced NaN for baseWeight="
                            + baseWeight + ", multiplier=" + multiplier);
        }

        return Math.min(raw, ceiling);
    }

    private static void requireFinitePositive(String name, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new WeightValidationException(name + " must be finite, got " + value);
        }
        if (value <= 0.0d) {
            throw new WeightValidationException(name + " must be strictly positive, got " + value);
        }
    }
}
