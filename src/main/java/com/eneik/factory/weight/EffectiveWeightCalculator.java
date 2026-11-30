package com.eneik.factory.weight;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * The single canonical calculator for effective weight.
 *
 * <p>Contract:
 * <ul>
 *   <li>effective weight = min(tier.baseWeight * multiplier, tier.ceiling)</li>
 *   <li>the tier ceiling is absolute: no multiplier can push a value above it</li>
 *   <li>a missing or negative multiplier is rejected with a typed error</li>
 *   <li>the same inputs always produce a bit-identical result (BigDecimal, fixed scale)</li>
 * </ul>
 */
public final class EffectiveWeightCalculator {

    /** Scale used for every returned value so results are bit-identical across calls. */
    public static final int RESULT_SCALE = 6;

    private static final MathContext MULTIPLY_CONTEXT = new MathContext(34, RoundingMode.HALF_UP);

    /**
     * Computes the effective weight for the given tier and multiplier.
     *
     * @param tier       the weight tier; must not be {@code null}
     * @param multiplier the multiplier; must not be {@code null} and must be non-negative
     * @return the effective weight, clamped to the tier ceiling and scaled to {@link #RESULT_SCALE}
     * @throws WeightValidationException if the tier is missing, or the multiplier is missing or negative
     */
    public BigDecimal compute(Tier tier, BigDecimal multiplier) {
        if (tier == null) {
            throw new WeightValidationException(
                    WeightValidationError.MISSING_TIER, "tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException(
                    WeightValidationError.MISSING_MULTIPLIER, "multiplier must not be null");
        }
        if (multiplier.signum() < 0) {
            throw new WeightValidationException(
                    WeightValidationError.NEGATIVE_MULTIPLIER,
                    "multiplier must be non-negative but was " + multiplier.toPlainString());
        }

        BigDecimal raw = tier.baseWeight().multiply(multiplier, MULTIPLY_CONTEXT);
        BigDecimal clamped = raw.min(tier.ceiling());
        return clamped.setScale(RESULT_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Convenience overload accepting a {@code double} multiplier.
     *
     * <p>The {@code double} is converted through its canonical string form so that
     * {@code 1e9} and {@code 1000000000.0} behave identically and deterministically.
     */
    public BigDecimal compute(Tier tier, double multiplier) {
        Objects.requireNonNull(tier, "tier must not be null");
        return compute(tier, BigDecimal.valueOf(multiplier));
    }
}
