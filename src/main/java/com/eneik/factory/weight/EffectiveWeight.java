package com.eneik.factory.weight;

/**
 * The resolved effective weight of a tier together with the term that decided it.
 *
 * <p>Rigid designation: {@link #weight()} is always
 * {@code min(tier.ceiling(), tier.baseWeight() * multiplier)} and
 * {@link #decidingTerm()} names which side of that minimum won. Consumers that
 * only need the number use {@link #weight()}; consumers that must explain the
 * number read {@link #decidingTerm()}.
 *
 * <p>Immutable and therefore safe to share.
 */
public final class EffectiveWeight {

    /** Which term of {@code min(product, cap)} produced the effective weight. */
    public enum DecidingTerm {
        /** The raw product {@code baseWeight * multiplier} was below the ceiling. */
        PRODUCT,
        /** The tier ceiling clamped the raw product. */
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
