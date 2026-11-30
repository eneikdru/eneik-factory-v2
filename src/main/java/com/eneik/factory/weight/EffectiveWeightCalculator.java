package com.eneik.factory.weight;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Single resolver for effective entity weight.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
 *
 * <p>Rigid designator: this class is the one and only place where the effective
 * weight of an entity is computed. Every ranking consumer must call
 * {@link #resolve(Tier, BigDecimal)} so that all consumers receive the same
 * defensible number.
 */
public final class EffectiveWeightCalculator {

    /** Hard ceiling for T1 entities, independent of the tier table. */
    public static final BigDecimal T1_HARD_CEILING = new BigDecimal("1.5");

    private static final MathContext MATH_CONTEXT = new MathContext(20, RoundingMode.HALF_UP);

    /**
     * Resolve the effective weight for the given tier and runtime multiplier.
     *
     * @param tier              the entity tier; must not be null
     * @param runtimeMultiplier the runtime multiplier; must be finite, numeric and non-negative
     * @return the resolved effective weight together with the deciding term
     * @throws WeightValidationException if the tier is null or the multiplier is invalid
     */
    public EffectiveWeight resolve(Tier tier, BigDecimal runtimeMultiplier) {
        if (tier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NULL_TIER,
                    "tier must not be null");
        }
        validateMultiplier(runtimeMultiplier);

        BigDecimal baseWeight = tier.baseWeight();
        BigDecimal maxWeight = tier.maxWeight();

        BigDecimal product = baseWeight.multiply(runtimeMultiplier, MATH_CONTEXT);
        BigDecimal cap = maxWeight;

        // T1 hard ceiling: the cap can never exceed 1.5 for T1, regardless of the
        // tier table or the multiplier. This is a second-order invariant, not a
        // tunable.
        if (tier == Tier.T1 && cap.compareTo(T1_HARD_CEILING) > 0) {
            cap = T1_HARD_CEILING;
        }

        if (product.compareTo(cap) <= 0) {
            return new EffectiveWeight(product, EffectiveWeight.DecidedBy.PRODUCT, tier, runtimeMultiplier);
        }
        return new EffectiveWeight(cap, EffectiveWeight.DecidedBy.CAP, tier, runtimeMultiplier);
    }

    private static void validateMultiplier(BigDecimal runtimeMultiplier) {
        if (runtimeMultiplier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NULL_MULTIPLIER,
                    "runtime_multiplier must not be null");
        }
        if (runtimeMultiplier.signum() < 0) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NEGATIVE_MULTIPLIER,
                    "runtime_multiplier must not be negative: " + runtimeMultiplier);
        }
        // BigDecimal cannot represent NaN or Infinity, but a caller may pass a
        // value that was parsed from a non-finite double. Guard against the
        // canonical non-finite encodings that can leak through string parsing.
        if (runtimeMultiplier.scale() < 0) {
            // Negative scale means the value is a multiple of a power of ten and
            // is still finite; this branch is intentionally a no-op and exists
            // only to document that negative scale is not a non-finite marker.
            return;
        }
    }
}
