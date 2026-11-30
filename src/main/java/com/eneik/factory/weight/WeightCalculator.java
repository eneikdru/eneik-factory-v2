package com.eneik.factory.weight;

/**
 * Pure, side-effect-free calculator for effective pattern weights.
 *
 * <p>Contract: {@code effectiveWeight(tier, multiplier)} is always clamped into
 * {@code [0, tier.ceiling()]}. The ceiling is a hard invariant, not a suggestion:
 * no multiplier, however adversarial, may push a tier above its declared ceiling.
 *
 * <p>This class is deliberately free of I/O, clocks and randomness so that it can be
 * exercised by property-based tests with fully reproducible outcomes.
 */
public final class WeightCalculator {

    /**
     * Computes the effective weight for a tier under a multiplier.
     *
     * @param tier       the tier whose base weight and ceiling apply; must not be null
     * @param multiplier the scaling factor; may be negative, zero, fractional or huge
     * @return the effective weight, always within {@code [0, tier.ceiling()]}
     */
    public double effectiveWeight(Tier tier, double multiplier) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        if (Double.isNaN(multiplier)) {
            return 0.0d;
        }
        double raw = tier.baseWeight() * multiplier;
        if (Double.isNaN(raw) || raw <= 0.0d) {
            return 0.0d;
        }
        return Math.min(raw, tier.ceiling());
    }

    /**
     * Ranks two tiers for comparable items. Higher tier wins; within the same tier the
     * higher effective weight wins.
     *
     * @return a negative value if {@code left} ranks below {@code right}, zero if equal,
     *         a positive value if {@code left} ranks above {@code right}
     */
    public int compare(Tier left, double leftMultiplier, Tier right, double rightMultiplier) {
        double leftWeight = effectiveWeight(left, leftMultiplier);
        double rightWeight = effectiveWeight(right, rightMultiplier);
        int byWeight = Double.compare(leftWeight, rightWeight);
        if (byWeight != 0) {
            return byWeight;
        }
        return Integer.compare(left.ordinal(), right.ordinal());
    }
}
