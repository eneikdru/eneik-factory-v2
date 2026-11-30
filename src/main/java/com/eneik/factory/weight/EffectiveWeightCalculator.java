package com.eneik.factory.weight;

/**
 * Single resolver for effective weight across every ranking consumer.
 *
 * <p>Formula (rigid, one meaning system-wide):
 * <pre>effective_weight = min(max_weight, base_weight * runtime_multiplier)</pre>
 *
 * <p>The result reports which term decided the value ({@code PRODUCT} or {@code CAP}) so
 * downstream consumers can defend the number without re-deriving it.
 */
public final class EffectiveWeightCalculator {

    /** Which term of {@code min(max_weight, base_weight * runtime_multiplier)} decided the value. */
    public enum DecisionTerm {
        PRODUCT,
        CAP
    }

    /** Immutable result of a resolution. */
    public static final class EffectiveWeight {
        private final double value;
        private final DecisionTerm decidedBy;
        private final double baseWeight;
        private final double runtimeMultiplier;
        private final double maxWeight;

        EffectiveWeight(double value,
                        DecisionTerm decidedBy,
                        double baseWeight,
                        double runtimeMultiplier,
                        double maxWeight) {
            this.value = value;
            this.decidedBy = decidedBy;
            this.baseWeight = baseWeight;
            this.runtimeMultiplier = runtimeMultiplier;
            this.maxWeight = maxWeight;
        }

        public double getValue() {
            return value;
        }

        public DecisionTerm getDecidedBy() {
            return decidedBy;
        }

        public double getBaseWeight() {
            return baseWeight;
        }

        public double getRuntimeMultiplier() {
            return runtimeMultiplier;
        }

        public double getMaxWeight() {
            return maxWeight;
        }
    }

    /**
     * Resolve the effective weight.
     *
     * @param baseWeight        the tier base weight (must be finite and non-negative)
     * @param runtimeMultiplier the runtime multiplier (must be finite and non-negative)
     * @param maxWeight         the tier cap (must be finite and non-negative)
     * @return the resolved weight together with the deciding term
     * @throws WeightValidationException if any input is non-finite or negative
     */
    public EffectiveWeight resolve(double baseWeight, double runtimeMultiplier, double maxWeight) {
        validateFiniteNonNegative(baseWeight, "baseWeight",
                WeightValidationException.CODE_NON_FINITE_BASE,
                WeightValidationException.CODE_NEGATIVE_BASE);
        validateFiniteNonNegative(runtimeMultiplier, "runtimeMultiplier",
                WeightValidationException.CODE_NON_FINITE_MULTIPLIER,
                WeightValidationException.CODE_NEGATIVE_MULTIPLIER);
        validateFiniteNonNegative(maxWeight, "maxWeight",
                WeightValidationException.CODE_NON_FINITE_CAP,
                WeightValidationException.CODE_NEGATIVE_CAP);

        double product = baseWeight * runtimeMultiplier;
        if (product <= maxWeight) {
            return new EffectiveWeight(product, DecisionTerm.PRODUCT,
                    baseWeight, runtimeMultiplier, maxWeight);
        }
        return new EffectiveWeight(maxWeight, DecisionTerm.CAP,
                baseWeight, runtimeMultiplier, maxWeight);
    }

    private static void validateFiniteNonNegative(double value,
                                                  String field,
                                                  String nonFiniteCode,
                                                  String negativeCode) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new WeightValidationException(nonFiniteCode, field,
                    field + " must be a finite number but was " + value);
        }
        if (value < 0.0d) {
            throw new WeightValidationException(negativeCode, field,
                    field + " must be non-negative but was " + value);
        }
    }
}
