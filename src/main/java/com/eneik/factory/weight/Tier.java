package com.eneik.factory.weight;

/**
 * Weight tier with a rigid, non-negotiable ceiling.
 *
 * <p>Rigid designation (BARCAN-TAG-02): each tier name binds to exactly one
 * base weight and one hard ceiling across the whole system. No code path may
 * produce an effective weight above {@link #ceiling()} for its tier.
 */
public enum Tier {
    T1(1.0d, 1.5d),
    T2(2.5d, 4.0d),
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
