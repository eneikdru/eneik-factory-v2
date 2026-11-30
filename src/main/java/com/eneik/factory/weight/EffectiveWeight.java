package com.eneik.factory.weight;

/**
 * Result of resolving an effective weight: the numeric value plus the term
 * (product or cap) that decided it.
 */
public record EffectiveWeight(double value, DecidingTerm decidedBy) {

    /** Which term of {@code min(max_weight, base_weight * runtime_multiplier)} won. */
    public enum DecidingTerm {
        PRODUCT,
        CAP
    }
}
