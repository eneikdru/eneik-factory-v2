package com.eneik.factory.weight;

/**
 * Rigid designation of the three weight tiers.
 *
 * <p>Each tier carries its base weight and its hard ceiling. These are the
 * only authoritative values in the system: any other place that needs a tier
 * ceiling must read it from here, never re-declare it.
 */
public enum Tier {

    /** Classical floor: base 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d),

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(5.0d, 8.0d);

    private final double baseWeight;
    private final double ceiling;

    Tier(double baseWeight, double ceiling) {
        this.baseWeight = baseWeight;
        this.ceiling = ceiling;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceiling() {
        return ceiling;
    }

    /**
     * Resolves a tier from its canonical name (case-insensitive).
     *
     * @param name tier name such as {@code T1}, {@code T2}, or {@code T3}
     * @return the matching {@link Tier}
     * @throws WeightValidationException if {@code name} is null, blank, or unknown
     */
    public static Tier fromName(String name) {
        if (name == null || name.isBlank()) {
            throw new WeightValidationException("tier", "tier must not be null or blank");
        }
        String normalized = name.trim().toUpperCase();
        for (Tier tier : values()) {
            if (tier.name().equals(normalized)) {
                return tier;
            }
        }
        throw new WeightValidationException("tier", "unknown tier: " + name);
    }
}
