package com.eneik.factory.weight;

/**
 * Single resolver for effective entity weight.
 *
 * <p>Rigid designation (BARCAN-TAG-02): there is exactly one definition of the
 * effective weight in the system:
 *
 * <pre>effective_weight = min(max_weight, base_weight * runtime_multiplier)</pre>
 *
 * <p>Every ranking consumer must call this resolver so that all consumers observe
 * the same defensible number.
 */
public final class EffectiveWeightCalculator {

    private EffectiveWeightCalculator() {
    }

    /**
     * Compute the effective weight for a single entity.
     *
     * @param baseWeight        the tier base weight (must be finite and non-negative)
     * @param maxWeight         the tier hard ceiling (must be finite and non-negative)
     * @param runtimeMultiplier the runtime multiplier (must be finite and non-negative)
     * @return the resolved weight together with the term that decided it
     * @throws WeightValidationException if any input is non-finite or negative
     */
    public static EffectiveWeight resolve(double baseWeight, double maxWeight, double runtimeMultiplier) {
        validateFiniteNonNegative("base_weight", baseWeight,
                WeightValidationException.CODE_BASE_NOT_FINITE,
                WeightValidationException.CODE_BASE_NEGATIVE);
        validateFiniteNonNegative("max_weight", maxWeight,
                WeightValidationException.CODE_MAX_NOT_FINITE,
                WeightValidationException.CODE_MAX_NEGATIVE);
        validateFiniteNonNegative("runtime_multiplier", runtimeMultiplier,
                WeightValidationException.CODE_MULTIPLIER_NOT_FINITE,
                WeightValidationException.CODE_MULTIPLIER_NEGATIVE);

        double product = baseWeight * runtimeMultiplier;
        if (Double.isInfinite(product) || Double.isNaN(product)) {
            throw new WeightValidationException(
                    "runtime_multiplier",
                    WeightValidationException.CODE_MULTIPLIER_NOT_FINITE,
                    "base_weight * runtime_multiplier overflowed to a non-finite value");
        }

        if (product <= maxWeight) {
            return new EffectiveWeight(product, EffectiveWeight.DecidedBy.PRODUCT);
        }
        return new EffectiveWeight(maxWeight, EffectiveWeight.DecidedBy.CAP);
    }

    private static void validateFiniteNonNegative(
            String field, double value, String notFiniteCode, String negativeCode) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new WeightValidationException(
                    field, notFiniteCode, field + " must be a finite number, got " + value);
        }
        if (value < 0.0d) {
            throw new WeightValidationException(
                    field, negativeCode, field + " must be non-negative, got " + value);
        }
    }
}
