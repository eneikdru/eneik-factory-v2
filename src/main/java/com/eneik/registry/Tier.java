package com.eneik.registry;

/**
 * Weight tier of a coded entity.
 *
 * <p>T3 (modern) outranks T2 (transitional), which outranks T1 (classical
 * floor). The tier carries the hard ceiling that the weighting layer must
 * respect.</p>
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
}
