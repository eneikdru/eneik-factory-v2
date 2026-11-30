package com.eneik.factory.weight;

/**
 * Canonical effective-weight calculator.
 *
 * <p>This is the single code path allowed to turn a (tier, base weight, multiplier)
 * triple into an effective weight. Every tier has a hard ceiling that cannot be
 * escaped by any multiplier, including extreme values such as {@code 1e9}.
 *
 * <p>Contract:
 * <ul>
 *   <li>T3: base 5.0, ceiling 8.0</li>
 *   <li>T2: base 2.5, ceiling 4.0</li>
 *   <li>T1: base 1.0, ceiling 1.5</li>
 * </ul>
 *
 * <p>Invalid input (null tier, null multiplier, non-finite multiplier, negative
 * multiplier) raises {@link WeightValidationException}. The calculator is pure:
 * it never persists anything, so a rejected input cannot leave partial state.
 */
public final class EffectiveWeightCalculator {

    /** Hard ceiling for T3 entities. */
    public static final double T3_CEILING = 8.0;

    /** Hard ceiling for T2 entities. */
    public static final double T2_CEILING = 4.0;

    /** Hard ceiling for T1 entities. */
    public static final double T1_CEILING = 1.5;

    /**
     * Computes the effective weight for the given tier and multiplier.
     *
     * @param tier       the weight tier; must not be {@code null}
     * @param multiplier the multiplier applied to the tier base weight; must be
     *                   finite and non-negative
     * @return the effective weight, clamped to the tier ceiling
     * @throws WeightValidationException if the tier is {@code null} or the
     *                                   multiplier is {@code null}, non-finite, or negative
     */
    public double compute(Tier tier, Double multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException("multiplier must not be null");
        }
        if (multiplier.isNaN() || multiplier.isInfinite()) {
            throw new WeightValidationException("multiplier must be finite: " + multiplier);
        }
        if (multiplier < 0.0d) {
            throw new WeightValidationException("multiplier must be non-negative: " + multiplier);
        }

        double raw = tier.baseWeight() * multiplier;
        double ceiling = ceilingFor(tier);
        if (raw > ceiling) {
            return ceiling;
        }
        return raw;
    }

    /**
     * Returns the hard ceiling for the given tier.
     *
     * @param tier the weight tier; must not be {@code null}
     * @return the ceiling for the tier
     * @throws WeightValidationException if the tier is {@code null}
     */
    public double ceilingFor(Tier tier) {
        if (tier == null) {
            throw new WeightValidationException("tier must not be null");
        }
        switch (tier) {
            case T3:
                return T3_CEILING;
            case T2:
                return T2_CEILING;
            case T1:
                return T1_CEILING;
            default:
                throw new WeightValidationException("unknown tier: " + tier);
        }
    }
}
