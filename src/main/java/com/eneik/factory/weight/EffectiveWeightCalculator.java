package com.eneik.factory.weight;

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
public final class EffectiveWeightCalculator {

    /**
     * Identifies which term decided the effective weight.
     *
     * <p>This is a rigid designation: {@link #PRODUCT} means the raw product
     * {@code baseWeight * multiplier} was returned unchanged; {@link #CAP} means
     * the tier ceiling clamped the product down.
     */
    public enum DecidingTerm {
        PRODUCT,
        CAP
    }

    /**
     * The effective weight together with the term that decided it.
     *
     * @param weight       the clamped effective weight, never above the tier ceiling
     * @param decidingTerm which term produced {@code weight}
     */
    public record EffectiveWeight(double weight, DecidingTerm decidingTerm) {
    }

    /**
     * Computes the effective weight for a tier and a multiplier.
     *
     * @param tier       the tier whose base weight and ceiling apply; must not be null
     * @param multiplier the positive multiplier; must not be null and must be &gt;= 0
     * @return the clamped effective weight, never above {@code tier.ceiling()}
     * @throws WeightValidationException if the tier is null, the multiplier is null,
     *                                   or the multiplier is negative
     */
    public double compute(Tier tier, Double multiplier) {
        return computeWithReason(tier, multiplier).weight();
    }

    /**
     * Computes the effective weight and reports which term decided it.
     *
     * @param tier       the tier whose base weight and ceiling apply; must not be null
     * @param multiplier the positive multiplier; must not be null and must be &gt;= 0
     * @return the clamped effective weight and its deciding term
     * @throws WeightValidationException if the tier is null, the multiplier is null,
     *                                   or the multiplier is negative
     */
    public EffectiveWeight computeWithReason(Tier tier, Double multiplier) {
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

        double raw = tier.baseWeight() * multiplier;
        double ceiling = tier.ceiling();

        // A single clamp point: no caller can bypass the ceiling.
        if (raw > ceiling) {
            return new EffectiveWeight(ceiling, DecidingTerm.CAP);
        }
        return new EffectiveWeight(raw, DecidingTerm.PRODUCT);
    }
}
