package com.eneik.factory.weights;

import java.util.Arrays;
import java.util.Optional;

/**
 * Rigid designator for the three weight tiers of the production system.
 *
 * <p>The identifiers {@code T1}, {@code T2}, {@code T3} are fixed for the whole system and
 * must not be renamed: they are the stable referents used by the read model, the API contract
 * and the calibration logic. Each tier carries its base weight and its hard ceiling.</p>
 */
public enum Tier {

    /** Base classical floor: base weight 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d),

    /** Transitional layer: base weight 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d),

    /** Modern entities: base weight 5.0, ceiling 8.0. */
    T3(5.0d, 8.0d);

    private final double baseWeight;
    private final double ceilingWeight;

    Tier(double baseWeight, double ceilingWeight) {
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
     * Resolves a tier from its rigid designator.
     *
     * @param raw the raw identifier, case-insensitive
     * @return the matching tier, or empty when the identifier is unknown
     */
    public static Optional<Tier> fromDesignator(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(java.util.Locale.ROOT);
        return Arrays.stream(values())
                .filter(tier -> tier.name().equals(normalized))
                .findFirst();
    }
}
