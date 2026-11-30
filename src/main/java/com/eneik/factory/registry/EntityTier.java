package com.eneik.factory.registry;

/**
 * Tier of a registry entity. The tier carries the hard ceiling that the
 * resolver must never exceed, regardless of the runtime multiplier.
 */
public enum EntityTier {
    T1(1.5),
    T2(4.0),
    T3(8.0);

    private final double hardCeiling;

    EntityTier(double hardCeiling) {
        this.hardCeiling = hardCeiling;
    }

    public double hardCeiling() {
        return hardCeiling;
    }
}
