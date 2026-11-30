package com.eneik.factory.weight;

/**
 * The one canonical effective-weight calculator.
 *
 * <p>Contract:
 * <ul>
 *   <li>effective weight = min(tier.baseWeight * multiplier, tier.ceiling)</li>
 *   <li>a negative, NaN or infinite multiplier is rejected with a typed
 *       {@link WeightValidationException}; nothing is clamped silently and
 *       nothing is persisted</li>
 *   <li>the computation is pure: identical inputs yield bit-identical output</li>
 * </ul>
 *
 * <p>Because the ceiling is applied with {@link Math#min(double, double)} on the
 * product, no multiplier — including {@code 1e9} — can push a tier above its
 * ceiling.
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight for a tier and multiplier.
     *
     * @param tier       the tier supplying base weight and ceiling; must not be null
     * @param multiplier the positive, finite multiplier to apply
     * @return the effective weight, never greater than {@code tier.ceiling()}
     * @throws WeightValidationException if the tier is missing or the multiplier
     *                                   is missing, negative, NaN or infinite
     */
    public double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier", "tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException("multiplier", "multiplier must not be null");
        }
        double m = multiplier;
        if (Double.isNaN(m)) {
            throw new WeightValidationException("multiplier", "multiplier must not be NaN");
        }
        if (Double.isInfinite(m)) {
            throw new WeightValidationException("multiplier", "multiplier must be finite");
        }
        if (m < 0.0d) {
            throw new WeightValidationException("multiplier", "multiplier must not be negative: " + m);
        }

        double product = tier.baseWeight() * m;
        return Math.min(product, tier.ceiling());
    }
}
