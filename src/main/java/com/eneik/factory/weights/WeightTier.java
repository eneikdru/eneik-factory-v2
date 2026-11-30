package com.eneik.factory.weights;

import java.util.Arrays;
import java.util.Optional;

/**
 * Rigid designator for the three-tier weight hierarchy.
 *
 * <p>T3 is the modern entity layer (base 5.0, ceiling 8.0), T2 the transitional
 * layer (base 2.5, ceiling 4.0), T1 the classical floor (base 1.0, hard ceiling
 * 1.5). The identifiers are fixed for the whole system: one identifier, one
 * meaning, in every module and environment.
 */
public enum WeightTier {

    T1(1.0d, 1.5d),
    T2(2.5d, 4.0d),
    T3(5.0d, 8.0d);

    private final double baseWeight;
    private final double ceilingWeight;

    WeightTier(double baseWeight, double ceilingWeight) {
        this.baseWeight = baseWeight;
        this.ceilingWeight = ceilingWeight;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceilingWeight() {
        return ceilingWeight;
    }

    /**
     * Resolves a tier from its external identifier.
     *
     * @param raw tier identifier as supplied by the caller, may be null
     * @return the matching tier, or empty when the identifier is unknown
     */
    public static Optional<WeightTier> fromIdentifier(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String normalized = raw.trim();
        return Arrays.stream(values())
                .filter(tier -> tier.name().equalsIgnoreCase(normalized))
                .findFirst();
    }
}
