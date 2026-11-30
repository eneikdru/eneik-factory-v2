package com.eneik.factory.registry;

/**
 * Three-tier weighting model.
 *
 * <p>T3 (modern) outranks T2 (transitional) which outranks T1 (classical floor). Each tier owns its
 * base weight and its hard ceiling; the ceiling is enforced by {@link #clamp(double)} so no caller
 * can push an entity above the cap of its own tier.
 */
public enum Tier {
    T1(1.0, 1.5),
    T2(2.5, 4.0),
    T3(5.0, 8.0);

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

    /** Clamps a weight into this tier's [0, ceiling] range. */
    public double clamp(double weight) {
        if (weight < 0.0) {
            return 0.0;
        }
        return Math.min(weight, ceiling);
    }
}
