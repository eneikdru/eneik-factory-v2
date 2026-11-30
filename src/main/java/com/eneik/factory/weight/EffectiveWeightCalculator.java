package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Single resolver for effective weights.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
 *
 * <p>The tier table enforces T3 (base=5.0, max=8.0) &gt;&gt; T2 (base=2.5, max=4.0) &gt;&gt;
 * T1 (base=1.0, hard ceiling max=1.5). The T1 ceiling is a hard invariant: no accepted
 * multiplier may push a T1 entity above 1.5.
 */
public final class EffectiveWeightCalculator {

    /** Which term of min(max_weight, base_weight * runtime_multiplier) decided the result. */
    public enum DecidingTerm {
        PRODUCT,
        CAP
    }

    /** Result of a resolution: the effective weight plus the term that decided it. */
    public record Resolution(double effectiveWeight, DecidingTerm decidingTerm) {
        public Resolution {
            Objects.requireNonNull(decidingTerm, "decidingTerm");
        }
    }

    private final TierTable tierTable;

    public EffectiveWeightCalculator(TierTable tierTable) {
        this.tierTable = Objects.requireNonNull(tierTable, "tierTable");
    }

    /**
     * Resolve the effective weight for the given tier and runtime multiplier.
     *
     * @throws WeightValidationException if the multiplier is non-numeric, negative, NaN or infinite
     */
    public Resolution resolve(Tier tier, double runtimeMultiplier) {
        Objects.requireNonNull(tier, "tier");
        validateMultiplier(runtimeMultiplier);

        double base = tierTable.baseWeight(tier);
        double max = tierTable.maxWeight(tier);
        double product = base * runtimeMultiplier;

        if (product >= max) {
            return new Resolution(max, DecidingTerm.CAP);
        }
        return new Resolution(product, DecidingTerm.PRODUCT);
    }

    /** Convenience overload returning only the numeric effective weight. */
    public double effectiveWeight(Tier tier, double runtimeMultiplier) {
        return resolve(tier, runtimeMultiplier).effectiveWeight();
    }

    private static void validateMultiplier(double runtimeMultiplier) {
        if (Double.isNaN(runtimeMultiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NOT_A_NUMBER,
                    "runtime_multiplier is NaN");
        }
        if (Double.isInfinite(runtimeMultiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NOT_FINITE,
                    "runtime_multiplier is infinite: " + runtimeMultiplier);
        }
        if (runtimeMultiplier < 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.Code.MULTIPLIER_NEGATIVE,
                    "runtime_multiplier is negative: " + runtimeMultiplier);
        }
    }
}
