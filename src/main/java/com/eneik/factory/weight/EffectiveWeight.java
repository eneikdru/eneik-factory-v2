package com.eneik.factory.weight;

/**
 * The resolved effective weight together with the term that decided it.
 *
 * <p>Immutable value object: the weight and the deciding term are fixed at
 * construction and cannot drift apart. {@link DecidingTerm#PRODUCT} means the
 * raw product {@code baseWeight * multiplier} was below the ceiling;
 * {@link DecidingTerm#CAP} means the tier ceiling clamped the product.
 */
public final class EffectiveWeight {

    /** Which term decided the effective weight. */
    public enum DecidingTerm {
        /** The raw product {@code baseWeight * multiplier} decided the result. */
        PRODUCT,
        /** The tier ceiling clamped the product and decided the result. */
        CAP
    }

    private final double weight;
    private final DecidingTerm decidingTerm;

    public EffectiveWeight(double weight, DecidingTerm decidingTerm) {
        if (decidingTerm == null) {
            throw new WeightValidationException("decidingTerm", "decidingTerm must not be null");
        }
        this.weight = weight;
        this.decidingTerm = decidingTerm;
    }

    public double weight() {
        return weight;
    }

    public DecidingTerm decidingTerm() {
        return decidingTerm;
    }

    @Override
    public String toString() {
        return "EffectiveWeight{weight=" + weight + ", decidingTerm=" + decidingTerm + '}';
    }
}
