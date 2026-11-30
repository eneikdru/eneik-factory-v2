package com.eneik.factory.weight;

/**
 * Canonical weight tier: the single source of truth for a tier's base weight
 * and its hard ceiling.
 *
 * <p>Rigid designation: the enum constant name fixes the tier's meaning across
 * every module. Base weight and ceiling live here and nowhere else, so no code
 * path can invent a looser ceiling for the same tier.
 */
public enum Tier {

    /** Base classical floor: base 1.0, hard ceiling 1.5. */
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
}
