package com.example.registry;

import java.util.Objects;

/**
 * Single rigid referent for effective weight computation across the registry.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
 *
 * <p>Every ranking consumer must call this resolver so that all consumers observe
 * the same defensible number for the same entity and multiplier.
 */
public final class EffectiveWeightResolver {

    /** Which term of the min() decided the effective weight. */
    public enum DecidingTerm {
        PRODUCT,
        CAP
    }

    /** Deterministic coded error raised on invalid resolver input. */
    public enum ErrorCode {
        MULTIPLIER_NOT_NUMERIC,
        MULTIPLIER_NEGATIVE,
        MULTIPLIER_NAN,
        MULTIPLIER_INFINITE,
        BASE_WEIGHT_INVALID,
        MAX_WEIGHT_INVALID,
        MAX_WEIGHT_BELOW_BASE
    }

    /** Coded, deterministic rejection of an invalid resolver input. */
    public static final class InvalidWeightInputException extends RuntimeException {
        private final ErrorCode code;

        public InvalidWeightInputException(ErrorCode code, String message) {
            super(message);
            this.code = Objects.requireNonNull(code, "code");
        }

        public ErrorCode getCode() {
            return code;
        }
    }

    /** Result of a resolution: the weight plus the term that decided it. */
    public static final class Resolution {
        private final double effectiveWeight;
        private final DecidingTerm decidingTerm;
        private final double product;
        private final double cap;

        Resolution(double effectiveWeight, DecidingTerm decidingTerm, double product, double cap) {
            this.effectiveWeight = effectiveWeight;
            this.decidingTerm = decidingTerm;
            this.product = product;
            this.cap = cap;
        }

        public double getEffectiveWeight() {
            return effectiveWeight;
        }

        public DecidingTerm getDecidingTerm() {
            return decidingTerm;
        }

        public double getProduct() {
            return product;
        }

        public double getCap() {
            return cap;
        }
    }

    /**
     * Resolve the effective weight for an entity.
     *
     * @param baseWeight        the tier base weight (e.g. T3=5.0, T2=2.5, T1=1.0)
     * @param maxWeight         the tier hard ceiling (e.g. T3=8.0, T2=4.0, T1=1.5)
     * @param runtimeMultiplier the runtime multiplier applied to the base weight
     * @return the resolution, including which term decided the result
     * @throws InvalidWeightInputException if any input is invalid
     */
    public Resolution resolve(double baseWeight, double maxWeight, double runtimeMultiplier) {
        validateBaseWeight(baseWeight);
        validateMaxWeight(maxWeight, baseWeight);
        validateMultiplier(runtimeMultiplier);

        double product = baseWeight * runtimeMultiplier;
        double cap = maxWeight;

        if (product <= cap) {
            return new Resolution(product, DecidingTerm.PRODUCT, product, cap);
        }
        return new Resolution(cap, DecidingTerm.CAP, product, cap);
    }

    private static void validateBaseWeight(double baseWeight) {
        if (Double.isNaN(baseWeight) || Double.isInfinite(baseWeight) || baseWeight < 0.0) {
            throw new InvalidWeightInputException(
                    ErrorCode.BASE_WEIGHT_INVALID,
                    "base_weight must be a finite non-negative number, got: " + baseWeight);
        }
    }

    private static void validateMaxWeight(double maxWeight, double baseWeight) {
        if (Double.isNaN(maxWeight) || Double.isInfinite(maxWeight) || maxWeight < 0.0) {
            throw new InvalidWeightInputException(
                    ErrorCode.MAX_WEIGHT_INVALID,
                    "max_weight must be a finite non-negative number, got: " + maxWeight);
        }
        if (maxWeight < baseWeight) {
            throw new InvalidWeightInputException(
                    ErrorCode.MAX_WEIGHT_BELOW_BASE,
                    "max_weight (" + maxWeight + ") must not be below base_weight (" + baseWeight + ")");
        }
    }

    private static void validateMultiplier(double runtimeMultiplier) {
        if (Double.isNaN(runtimeMultiplier)) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_NAN,
                    "runtime_multiplier must not be NaN");
        }
        if (Double.isInfinite(runtimeMultiplier)) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_INFINITE,
                    "runtime_multiplier must be finite, got: " + runtimeMultiplier);
        }
        if (runtimeMultiplier < 0.0) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_NEGATIVE,
                    "runtime_multiplier must be non-negative, got: " + runtimeMultiplier);
        }
    }
}
