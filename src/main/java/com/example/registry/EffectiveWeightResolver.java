package com.example.registry;

import java.util.Objects;

/**
 * Single rigid referent for effective entity weight.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
 *
 * <p>Tier ceilings (T3 base=5.0 max=8.0, T2 base=2.5 max=4.0, T1 base=1.0 max=1.5) are
 * enforced by the caller-supplied {@link WeightTier}; this resolver never invents a cap.
 */
public final class EffectiveWeightResolver {

    /** Which term decided the effective weight. */
    public enum DecisionTerm {
        PRODUCT,
        CAP
    }

    /** Deterministic coded validation failures. */
    public enum ErrorCode {
        MULTIPLIER_NOT_NUMERIC,
        MULTIPLIER_NEGATIVE,
        MULTIPLIER_NAN,
        MULTIPLIER_INFINITE,
        BASE_WEIGHT_INVALID,
        MAX_WEIGHT_INVALID
    }

    /** Coded, deterministic rejection. */
    public static final class InvalidWeightInputException extends IllegalArgumentException {
        private final ErrorCode code;

        public InvalidWeightInputException(ErrorCode code, String message) {
            super(code.name() + ": " + message);
            this.code = Objects.requireNonNull(code, "code");
        }

        public ErrorCode code() {
            return code;
        }
    }

    /** Resolved weight plus the term that decided it. */
    public static final class EffectiveWeight {
        private final double value;
        private final DecisionTerm decidedBy;

        EffectiveWeight(double value, DecisionTerm decidedBy) {
            this.value = value;
            this.decidedBy = decidedBy;
        }

        public double value() {
            return value;
        }

        public DecisionTerm decidedBy() {
            return decidedBy;
        }
    }

    /**
     * Resolve the effective weight for a tier.
     *
     * @param tier the tier supplying base_weight and max_weight
     * @param runtimeMultiplier the runtime multiplier; must be finite and non-negative
     * @return the capped weight and the term that decided it
     * @throws InvalidWeightInputException with a deterministic {@link ErrorCode}
     */
    public EffectiveWeight resolve(WeightTier tier, double runtimeMultiplier) {
        Objects.requireNonNull(tier, "tier");
        validateMultiplier(runtimeMultiplier);
        validateBaseWeight(tier.baseWeight());
        validateMaxWeight(tier.maxWeight());

        double product = tier.baseWeight() * runtimeMultiplier;
        if (product >= tier.maxWeight()) {
            return new EffectiveWeight(tier.maxWeight(), DecisionTerm.CAP);
        }
        return new EffectiveWeight(product, DecisionTerm.PRODUCT);
    }

    /**
     * Resolve from a raw, possibly non-numeric multiplier string.
     *
     * @param tier the tier supplying base_weight and max_weight
     * @param rawMultiplier the raw multiplier text
     * @return the capped weight and the term that decided it
     * @throws InvalidWeightInputException with a deterministic {@link ErrorCode}
     */
    public EffectiveWeight resolve(WeightTier tier, String rawMultiplier) {
        Objects.requireNonNull(tier, "tier");
        if (rawMultiplier == null) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_NOT_NUMERIC, "multiplier is null");
        }
        double parsed;
        try {
            parsed = Double.parseDouble(rawMultiplier.trim());
        } catch (NumberFormatException e) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_NOT_NUMERIC, "multiplier is not numeric: " + rawMultiplier);
        }
        return resolve(tier, parsed);
    }

    private static void validateMultiplier(double multiplier) {
        if (Double.isNaN(multiplier)) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_NAN, "multiplier is NaN");
        }
        if (Double.isInfinite(multiplier)) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_INFINITE, "multiplier is infinite");
        }
        if (multiplier < 0.0d) {
            throw new InvalidWeightInputException(
                    ErrorCode.MULTIPLIER_NEGATIVE, "multiplier is negative: " + multiplier);
        }
    }

    private static void validateBaseWeight(double baseWeight) {
        if (Double.isNaN(baseWeight) || Double.isInfinite(baseWeight) || baseWeight < 0.0d) {
            throw new InvalidWeightInputException(
                    ErrorCode.BASE_WEIGHT_INVALID, "base weight invalid: " + baseWeight);
        }
    }

    private static void validateMaxWeight(double maxWeight) {
        if (Double.isNaN(maxWeight) || Double.isInfinite(maxWeight) || maxWeight < 0.0d) {
            throw new InvalidWeightInputException(
                    ErrorCode.MAX_WEIGHT_INVALID, "max weight invalid: " + maxWeight);
        }
    }
}
