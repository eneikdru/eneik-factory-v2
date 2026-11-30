package com.eneik.factory.weight;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * The single canonical calculator for effective weight.
 *
 * <p>Contract (rigid, fixed for all call sites):
 * <ul>
 *   <li>effective = tier.baseWeight * multiplier, clamped to tier.ceiling</li>
 *   <li>multiplier must be present and strictly positive</li>
 *   <li>the result is deterministic: identical inputs yield bit-identical output</li>
 * </ul>
 *
 * <p>All arithmetic uses {@link BigDecimal} with a fixed {@link MathContext} so
 * that no floating-point drift can occur between two invocations.
 */
public final class EffectiveWeightCalculator {

    /** Fixed precision used for every multiplication; keeps results reproducible. */
    private static final MathContext MATH_CONTEXT = new MathContext(20, RoundingMode.HALF_UP);

    /**
     * Computes the effective weight for the given tier and multiplier.
     *
     * @param tier       the weight tier; must not be null
     * @param multiplier the multiplier; must not be null and must be strictly positive
     * @return the effective weight, never exceeding {@code tier.ceiling()}
     * @throws WeightValidationException if the tier is null, the multiplier is null,
     *                                   or the multiplier is not strictly positive
     */
    public BigDecimal compute(Tier tier, BigDecimal multiplier) {
        if (tier == null) {
            throw new WeightValidationException("tier", "tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException("multiplier", "multiplier must not be null");
        }
        if (multiplier.signum() <= 0) {
            throw new WeightValidationException(
                    "multiplier", "multiplier must be strictly positive, got " + multiplier.toPlainString());
        }

        BigDecimal raw = tier.baseWeight().multiply(multiplier, MATH_CONTEXT);
        BigDecimal ceiling = tier.ceiling();
        BigDecimal clamped = raw.compareTo(ceiling) > 0 ? ceiling : raw;
        return clamped.stripTrailingZeros();
    }

    /**
     * Convenience overload accepting a {@link Number} multiplier.
     *
     * @param tier       the weight tier; must not be null
     * @param multiplier the multiplier; must not be null
     * @return the effective weight
     * @throws WeightValidationException if inputs are invalid
     */
    public BigDecimal compute(Tier tier, Number multiplier) {
        Objects.requireNonNull(multiplier, "multiplier");
        return compute(tier, new BigDecimal(multiplier.toString()));
    }
}
