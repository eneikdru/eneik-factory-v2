package com.eneik.factory.weight;

import java.util.Objects;

/**
 * Single resolver for effective entity weight.
 *
 * <p>Computes {@code min(max_weight, base_weight * runtime_multiplier)} and validates its
 * input, so that every ranking consumer receives the same defensible number.
 *
 * <p>Invariants (BARCAN-TAG-02 RIGID-DESIGNATOR):
 * <ul>
 *   <li>The cap is a rigid designator: T1 can never exceed its hard ceiling of 1.5.</li>
 *   <li>Invalid multipliers are rejected with a deterministic coded error, never a weight.</li>
 *   <li>The response states which term (product or cap) decided the result.</li>
 * </ul>
 */
public final class EffectiveWeightCalculator {

    /** Term that decided the effective weight. */
    public enum DecidingTerm {
        PRODUCT,
        CAP
    }

    /** Result of a resolution: the effective weight plus the term that decided it. */
    public record Resolution(double effectiveWeight, DecidingTerm decidedBy) {
        public Resolution {
            Objects.requireNonNull(decidedBy, "decidedBy");
        }
    }

    private EffectiveWeightCalculator() {
    }

    /**
     * Resolve the effective weight for a tier.
     *
     * @param tier              the weight tier (carries base weight and max weight)
     * @param runtimeMultiplier the runtime multiplier; must be finite and non-negative
     * @return the effective weight and the term that decided it
     * @throws WeightValidationException if the multiplier is non-numeric, negative, NaN or infinite
     */
    public static Resolution resolve(Tier tier, double runtimeMultiplier) {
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
        if (product >= cap) {
            return new Resolution(cap, DecidingTerm.CAP);
        }
        return new Resolution(product, DecidingTerm.PRODUCT);
    }
}
