package com.eneik.factory.weights;

import java.util.Objects;

/**
 * The single canonical calculator for effective weight.
 *
 * <p>Every code path that needs an effective weight must go through this class so
 * that no tier can escape its ceiling. The computation is pure and deterministic:
 * identical inputs always produce bit-identical results (no time, no randomness,
 * no floating-point drift across repeated calls).
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for a tier and multiplier.
     *
     * @param tier       the weight tier, must not be {@code null}
     * @param multiplier the multiplier, must be finite and non-negative
     * @return {@code min(tier.baseWeight() * multiplier, tier.ceiling())}
     * @throws WeightValidationException if the tier is missing or the multiplier is
     *                                   missing, negative, NaN or infinite
     */
    public double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier", "tier must not be missing");
        }
        if (multiplier == null) {
            throw new WeightValidationException("multiplier", "multiplier must not be missing");
        }
        double m = multiplier;
        if (Double.isNaN(m)) {
            throw new WeightValidationException("multiplier", "multiplier must not be NaN");
        }
        if (Double.isInfinite(m)) {
            throw new WeightValidationException("multiplier", "multiplier must be finite");
        }
        if (m < 0.0d) {
            throw new WeightValidationException("multiplier", "multiplier must not be negative");
        }

        double raw = tier.baseWeight() * m;
        double ceiling = tier.ceiling();
        // Clamp: the tier ceiling is a hard invariant, never exceeded.
        return raw > ceiling ? ceiling : raw;
    }

    /**
     * Convenience overload with a primitive multiplier.
     */
    public double compute(Tier tier, double multiplier) {
        return compute(tier, Double.valueOf(multiplier));
    }

    /**
     * Computes the effective weight for a tier using its base weight (multiplier 1.0).
     */
    public double computeBase(Tier tier) {
        Objects.requireNonNull(tier, "tier");
        return compute(tier, 1.0d);
    }
}
