package com.eneik.factory.weight;

/**
 * Single authoritative resolver for effective entity weight.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
 *
 * <p>This is the only place in the backend where an effective weight is computed.
 * Every ranking consumer must call this resolver so that all consumers receive the
 * same defensible number for the same inputs.
 */
public final class EffectiveWeightCalculator {

    /** Which term decided the effective weight. */
    public enum DecisionTerm {
        /** The product base_weight * runtime_multiplier was below the cap. */
        PRODUCT,
        /** The cap max_weight was reached or exceeded by the product. */
        CAP
    }

    /** Result of a resolution: the effective weight and the term that decided it. */
    public record Resolution(double effectiveWeight, DecisionTerm decidedBy) {
    }

    /**
     * Resolve the effective weight for a single entity.
     *
     * @param baseWeight        the tier base weight, must be finite and non-negative
     * @param maxWeight         the tier hard ceiling, must be finite and non-negative
     * @param runtimeMultiplier the runtime multiplier, must be finite and non-negative
     * @return the effective weight and the term that decided it
     * @throws WeightValidationException if any input is non-numeric, negative, NaN or infinite
     */
    public Resolution resolve(double baseWeight, double maxWeight, double runtimeMultiplier) {
        requireFiniteNonNegative("baseWeight", baseWeight);
        requireFiniteNonNegative("maxWeight", maxWeight);
        requireFiniteNonNegative("runtimeMultiplier", runtimeMultiplier);

        double product = baseWeight * runtimeMultiplier;
        if (Double.isNaN(product) || Double.isInfinite(product)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NON_FINITE_PRODUCT,
                    "baseWeight * runtimeMultiplier overflowed to a non-finite value");
        }

        if (product >= maxWeight) {
            return new Resolution(maxWeight, DecisionTerm.CAP);
        }
        return new Resolution(product, DecisionTerm.PRODUCT);
    }

    /**
     * Convenience overload resolving against a tier's declared base and max weights.
     *
     * @throws WeightValidationException if the tier is null or any input is invalid
     */
    public Resolution resolve(Tier tier, double runtimeMultiplier) {
        if (tier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MISSING_TIER,
                    "tier must not be null");
        }
        return resolve(tier.baseWeight(), tier.maxWeight(), runtimeMultiplier);
    }

    private static void requireFiniteNonNegative(String name, double value) {
        if (Double.isNaN(value)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NON_NUMERIC_INPUT,
                    name + " must be a number, got NaN");
        }
        if (Double.isInfinite(value)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NON_FINITE_INPUT,
                    name + " must be finite, got " + value);
        }
        if (value < 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NEGATIVE_INPUT,
                    name + " must be non-negative, got " + value);
        }
    }
}
