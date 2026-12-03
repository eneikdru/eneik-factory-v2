package com.eneik.factory.weight;

import org.springframework.stereotype.Component;

/**
 * The single canonical calculator for effective weight.
 *
 * <p>Contract:
 * <ul>
 *   <li>effective = min(tier.baseWeight * multiplier, tier.ceiling)</li>
 *   <li>a tier can never exceed its ceiling through any code path</li>
 *   <li>a negative or missing multiplier raises a typed validation error</li>
 *   <li>the same inputs always produce a bit-identical result</li>
 * </ul>
 *
 * <p>This class is stateless and therefore safe to share.
 */
@Component
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for a tier and a multiplier.
     *
     * @param tier       the tier whose base weight and ceiling apply; must not be null
     * @param multiplier the non-negative finite multiplier; must not be null
     * @return the clamped effective weight, never above {@code tier.ceiling()}
     * @throws WeightValidationException if the tier is null, the multiplier is null,
     *                                   non-finite, or negative
     */
    public double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier", "tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException("multiplier", "multiplier must not be null");
        }
        if (multiplier.isNaN() || multiplier.isInfinite()) {
            throw new WeightValidationException("multiplier", "multiplier must be a finite number");
        }
        if (multiplier < 0.0d) {
            throw new WeightValidationException("multiplier", "multiplier must not be negative");
        }
        if (multiplier == 0.0d) {
            // Normalize -0.0d to +0.0d so results are bit-identical.
            return 0.0d;
        }

        double raw = tier.baseWeight() * multiplier;
        double ceiling = tier.ceiling();

        // A single clamp point: no caller can bypass the ceiling.
        if (raw > ceiling) {
            return ceiling;
        }
        return raw;
    }

    /**
     * Resolves the tier by name and computes the effective weight.
     *
     * @param tierName   the tier name ({@code T1}, {@code T2}, or {@code T3})
     * @param multiplier the non-negative finite multiplier; must not be null
     * @return the clamped effective weight, never above the tier's ceiling
     * @throws WeightValidationException if the tier is invalid or the multiplier is invalid
     */
    public double compute(String tierName, Double multiplier) {
        return compute(Tier.fromName(tierName), multiplier);
    }
}
