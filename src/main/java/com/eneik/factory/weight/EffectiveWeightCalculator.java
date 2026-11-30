package com.eneik.factory.weight;

/**
 * The single canonical calculator of effective weight.
 *
 * <p>Contract:
 * <ul>
 *   <li>effective weight = min(tier.baseWeight * multiplier, tier.ceiling)</li>
 *   <li>a missing ({@code null}), negative or non-finite multiplier is rejected
 *       with {@link InvalidMultiplierException} and no value is produced;</li>
 *   <li>the computation is pure and deterministic: identical inputs always
 *       yield bit-identical results.</li>
 * </ul>
 *
 * <p>No other code path may compute effective weight; every caller must route
 * through this class so that no tier can escape its ceiling.
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight of an entity of the given tier.
     *
     * @param tier       the entity tier, must not be {@code null}
     * @param multiplier the multiplier applied to the tier base weight, must be
     *                   finite and non-negative
     * @return the effective weight, never greater than {@code tier.ceiling()}
     * @throws IllegalArgumentException     if {@code tier} is {@code null}
     * @throws InvalidMultiplierException   if {@code multiplier} is {@code null},
     *                                      negative, NaN or infinite
     */
    public double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        if (multiplier == null) {
            throw new InvalidMultiplierException("multiplier is missing", null);
        }
        if (multiplier.isNaN() || multiplier.isInfinite()) {
            throw new InvalidMultiplierException(
                    "multiplier must be finite, got " + multiplier, multiplier);
        }
        if (multiplier < 0.0d) {
            throw new InvalidMultiplierException(
                    "multiplier must be non-negative, got " + multiplier, multiplier);
        }

        double raw = tier.baseWeight() * multiplier;
        return Math.min(raw, tier.ceiling());
    }
}
