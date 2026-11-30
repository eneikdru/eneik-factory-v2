package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Single resolver for effective entity weight.
 *
 * <p>Contract (rigid): {@code effective_weight = min(max_weight, base_weight * runtime_multiplier)}.
 * The result always reports which term decided it (the product or the cap) so every ranking
 * consumer receives the same defensible number and the same explanation.
 */
public final class EffectiveWeightCalculator {

    /** Which term of {@code min(max_weight, base_weight * runtime_multiplier)} decided the result. */
    public enum DecidedBy {
        PRODUCT,
        CAP
    }

    /** Result of a resolution: the effective weight plus the term that decided it. */
    public record Resolution(double effectiveWeight, DecidedBy decidedBy) {
        public Resolution {
            Objects.requireNonNull(decidedBy, "decidedBy");
        }
    }

    /**
     * Resolve the effective weight for a tier.
     *
     * @param tier              the weight tier (carries base weight and hard ceiling)
     * @param runtimeMultiplier the runtime multiplier; must be finite and non-negative
     * @return the effective weight and the term that decided it
     * @throws WeightValidationException if the multiplier is non-numeric, negative, NaN or infinite
     */
    public Resolution resolve(Tier tier, double runtimeMultiplier) {
        Objects.requireNonNull(tier, "tier");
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

        double product = tier.baseWeight() * runtimeMultiplier;
        double cap = tier.maxWeight();
        if (product <= cap) {
            return new Resolution(product, DecidedBy.PRODUCT);
        }
        return new Resolution(cap, DecidedBy.CAP);
    }
}
