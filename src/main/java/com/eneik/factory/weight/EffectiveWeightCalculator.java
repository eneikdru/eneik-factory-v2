package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Canonical effective-weight calculator.
 *
 * <p>This is the single code path permitted to produce an effective weight. Every caller
 * (ranking, retrieval, calibration) must go through {@link #compute(Tier, double, double)}
 * so that no tier can escape its ceiling through any other path.
 *
 * <p>Contract:
 * <ul>
 *   <li>Inputs are validated first; invalid input yields a typed
 *       {@link WeightValidationException} and no value is produced.</li>
 *   <li>The raw product {@code base * multiplier} is clamped to the tier ceiling.</li>
 *   <li>The computation is pure: identical inputs always yield bit-identical output.</li>
 * </ul>
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for an entity.
     *
     * @param tier       the weight tier of the entity; must not be {@code null}
     * @param baseWeight the tier base weight; must be finite and strictly positive
     * @param multiplier the ranking multiplier; must be finite and strictly positive
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if any input is missing or invalid
     */
    public double compute(Tier tier, double baseWeight, double multiplier) {
        validate(tier, baseWeight, multiplier);

        double raw = baseWeight * multiplier;
        double ceiling = tier.ceiling();

        // Clamp after multiplication: a huge multiplier can never lift a value past the ceiling.
        if (raw > ceiling) {
            return ceiling;
        }
        if (raw < 0.0d) {
            // Defensive: validated inputs are positive, but never return a negative weight.
            return 0.0d;
        }
        return raw;
    }

    /**
     * Convenience overload using the tier's own base weight.
     *
     * @param tier       the weight tier of the entity; must not be {@code null}
     * @param multiplier the ranking multiplier; must be finite and strictly positive
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if any input is missing or invalid
     */
    public double compute(Tier tier, double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier must not be null");
        }
        return compute(tier, tier.baseWeight(), multiplier);
    }

    private void validate(Tier tier, double baseWeight, double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier must not be null");
        }
        if (!Double.isFinite(baseWeight) || baseWeight <= 0.0d) {
            throw new WeightValidationException(
                    "baseWeight must be finite and strictly positive, was: " + baseWeight);
        }
        if (!Double.isFinite(multiplier) || multiplier <= 0.0d) {
            throw new WeightValidationException(
                    "multiplier must be finite and strictly positive, was: " + multiplier);
        }
        Objects.requireNonNull(tier, "tier");
    }
}
